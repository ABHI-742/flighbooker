package com.abhi.flightreservation.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

import com.abhi.flightreservation.services.UserDetailsServiceImp;

/**
 * Access rules:
 * <ul>
 * <li>Home, registration, login and static files are public.</li>
 * <li>Searching and booking flights need a signed-in user.</li>
 * <li>The check-in REST API ({@code /reservations/**}) needs the {@code ADMIN} role and uses HTTP Basic.</li>
 * <li>{@code /internal/**} (the itinerary PDF for notification-hub) needs the shared service token in
 * {@code X-Service-Token}.</li>
 * <li>Health checks are public. Prometheus metrics are public only on the management port.</li>
 * </ul>
 */
@Configuration
@EnableWebSecurity
public class SecurityConfiguration {

	public static final String CHECK_IN_ROLE = "ADMIN";

	private static final RequestMatcher CHECK_IN_API = new OrRequestMatcher(
			new AntPathRequestMatcher("/reservations"), new AntPathRequestMatcher("/reservations/**"));

	/** Service-to-service endpoints (the itinerary PDF for notification-hub). */
	private static final RequestMatcher INTERNAL_API = new AntPathRequestMatcher("/internal/**");

	@Value("${management.server.port:-1}")
	private int managementPort;

	/** Shared with notification-hub. Unset means nobody can call /internal/**. */
	@Value("${app.service-token:}")
	private String serviceToken;

	private boolean hasServiceToken(jakarta.servlet.http.HttpServletRequest request) {
		String presented = request.getHeader("X-Service-Token");
		return serviceToken != null && !serviceToken.isBlank() && presented != null
				&& java.security.MessageDigest.isEqual(serviceToken.getBytes(java.nio.charset.StandardCharsets.UTF_8),
						presented.getBytes(java.nio.charset.StandardCharsets.UTF_8));
	}

	@Bean
	public BCryptPasswordEncoder bCryptPasswordEncoder() {
		return new BCryptPasswordEncoder();
	}

	@Bean
	public SecurityContextRepository securityContextRepository() {
		return new HttpSessionSecurityContextRepository();
	}

	@Bean
	public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
		http
			.authorizeHttpRequests(requests -> requests
				.requestMatchers("/", "/index", "/showReg", "/registerUser", "/showLogin", "/login", "/css/**", "/error")
				.permitAll()
				// Load balancers and orchestrators probe health without credentials; it reveals only UP or DOWN.
				.requestMatchers("/actuator/health", "/actuator/health/**", "/livez", "/readyz").permitAll()
				// Metrics are public only on the management port, which is not published outside the
				// container network; on the app port they need an admin.
				.requestMatchers(request -> request.getLocalPort() == managementPort
						&& request.getRequestURI().equals("/actuator/prometheus")).permitAll()
				.requestMatchers("/actuator/prometheus").hasAuthority(CHECK_IN_ROLE)
				.requestMatchers(CHECK_IN_API).hasAuthority(CHECK_IN_ROLE)
				.requestMatchers(INTERNAL_API).access((authentication, context) ->
						new org.springframework.security.authorization.AuthorizationDecision(hasServiceToken(context.getRequest())))
				.anyRequest().authenticated())
			.securityContext(context -> context.securityContextRepository(securityContextRepository()))
			.httpBasic(Customizer.withDefaults())
			.exceptionHandling(errors -> errors
				.defaultAuthenticationEntryPointFor(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED), CHECK_IN_API)
				.defaultAuthenticationEntryPointFor(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED), INTERNAL_API)
				.defaultAuthenticationEntryPointFor(new LoginUrlAuthenticationEntryPoint("/showLogin"),
						AnyRequestMatcher.INSTANCE))
			// Browser forms carry a CSRF token (Thymeleaf adds it to th:action forms); the stateless
			// check-in API authenticates every request with HTTP Basic instead of a session cookie.
			.csrf(csrf -> csrf.ignoringRequestMatchers(CHECK_IN_API, INTERNAL_API));

		return http.build();
	}

	@Bean
	public AuthenticationManager authenticationManager(AuthenticationConfiguration authenticationConfiguration)
			throws Exception {
		return authenticationConfiguration.getAuthenticationManager();
	}

	@Bean
	public UserDetailsService userDetailsService() {
		return new UserDetailsServiceImp();
	}

	@Bean
	public AuthenticationProvider authenticationProvider() {
		DaoAuthenticationProvider authenticationProvider = new DaoAuthenticationProvider();
		authenticationProvider.setUserDetailsService(userDetailsService());
		authenticationProvider.setPasswordEncoder(bCryptPasswordEncoder());
		return authenticationProvider;
	}
}
