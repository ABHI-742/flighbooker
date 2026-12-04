package com.abhi.flightreservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.sql.Date;
import java.sql.Timestamp;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import com.abhi.flightreservation.entities.Flight;
import com.abhi.flightreservation.entities.Role;
import com.abhi.flightreservation.entities.User;
import com.abhi.flightreservation.repos.FlightRepository;
import com.abhi.flightreservation.repos.PassengerRepository;
import com.abhi.flightreservation.repos.ReservationRepository;
import com.abhi.flightreservation.repos.RoleRepository;
import com.abhi.flightreservation.repos.UserRepository;

@SpringBootTest
@AutoConfigureMockMvc
class SecurityAndBookingTests {

	private static final String PASSWORD = "correct-horse";

	@Autowired MockMvc mvc;
	@Autowired UserRepository users;
	@Autowired RoleRepository roles;
	@Autowired FlightRepository flights;
	@Autowired ReservationRepository reservations;
	@Autowired PassengerRepository passengers;
	@Autowired BCryptPasswordEncoder encoder;
	@Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

	private Flight flight;

	@BeforeEach
	void setUp() {
		reservations.deleteAll();
		passengers.deleteAll();
		users.deleteAll();
		roles.deleteAll();
		flights.deleteAll();
		Role admin = new Role();
		admin.setName("ADMIN");
		roles.save(admin);
		createUser("agent@example.com", Set.of(admin));
		createUser("traveller@example.com", Set.of());
		flight = new Flight();
		flight.setFlightNumber("AA1");
		flight.setOperatingAirlines("American Airlines");
		flight.setDepartureCity("AUS");
		flight.setArrivalCity("NYC");
		flight.setDateOfDeparture(Date.valueOf("2026-02-05"));
		flight.setEstimatedDepartureTime(Timestamp.valueOf("2026-02-05 03:14:07"));
		flight = flights.save(flight);
	}

	private void createUser(String email, Set<Role> userRoles) {
		User user = new User();
		user.setEmail(email);
		user.setPassword(encoder.encode(PASSWORD));
		user.setRoles(new java.util.HashSet<>(userRoles));
		users.save(user);
	}

	private MockHttpSession login(String email) throws Exception {
		MockHttpSession session = new MockHttpSession();
		mvc.perform(post("/login").session(session).with(csrf()).param("email", email).param("password", PASSWORD))
			.andExpect(view().name("findFlights"));
		return session;
	}

	@Test
	void checkInApiRejectsAnonymousCallers() throws Exception {
		mvc.perform(get("/reservations/1")).andExpect(status().isUnauthorized());
	}

	@Test
	void checkInApiRejectsUsersWithoutTheAdminRole() throws Exception {
		mvc.perform(get("/reservations/1").with(httpBasic("traveller@example.com", PASSWORD)))
			.andExpect(status().isForbidden());
	}

	@Test
	void checkInApiAllowsAdminsAndReturns404ForUnknownReservations() throws Exception {
		mvc.perform(get("/reservations/999").with(httpBasic("agent@example.com", PASSWORD)))
			.andExpect(status().isNotFound());
	}

	@Test
	void bookingPagesRedirectAnonymousVisitorsToLogin() throws Exception {
		mvc.perform(get("/showCompleteReservation").param("flightId", flight.getId().toString()))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("**/showLogin"));
	}

	@Test
	void wrongPasswordShowsAMessageInsteadOfAnError() throws Exception {
		mvc.perform(post("/login").with(csrf()).param("email", "traveller@example.com").param("password", "nope"))
			.andExpect(status().isOk())
			.andExpect(view().name("login/login"))
			.andExpect(model().attributeExists("msg"));
	}

	@Test
	void formsWithoutACsrfTokenAreRejected() throws Exception {
		mvc.perform(post("/login").param("email", "traveller@example.com").param("password", PASSWORD))
			.andExpect(status().isForbidden());
	}

	@Test
	void registrationIgnoresRolesSentByTheClientAndTheNewUserCanLogIn() throws Exception {
		Long adminRoleId = roles.findAll().get(0).getId();
		mvc.perform(post("/registerUser").with(csrf())
				.param("email", "new@example.com")
				.param("password", PASSWORD)
				.param("confirmPassword", PASSWORD)
				.param("roles[0].id", adminRoleId.toString()))
			.andExpect(view().name("login/login"));

		User saved = users.findByEmail("new@example.com");
		assertThat(jdbc.queryForObject("select count(*) from user_role where user_id = ?", Integer.class, saved.getId()))
			.isZero();
		assertThat(saved.getPassword()).isNotEqualTo(PASSWORD);

		MockHttpSession session = login("new@example.com");
		mvc.perform(get("/reservations/1").session(session)).andExpect(status().isForbidden());
	}

	@Test
	void registrationRejectsMismatchedPasswords() throws Exception {
		mvc.perform(post("/registerUser").with(csrf())
				.param("email", "other@example.com")
				.param("password", PASSWORD)
				.param("confirmPassword", "something-else"))
			.andExpect(view().name("login/registerUser"));
		assertThat(users.findByEmail("other@example.com")).isNull();
	}

	@Test
	void signedInUserCanBookEvenWhenTheItineraryEmailFails() throws Exception {
		MockHttpSession session = login("traveller@example.com");
		mvc.perform(post("/completeReservation").session(session).with(csrf())
				.param("flightId", flight.getId().toString())
				.param("passengerFirstName", "Ada")
				.param("passengerLastName", "Lovelace")
				.param("passengerEmail", "ada@example.com"))
			.andExpect(status().isOk())
			.andExpect(view().name("reservationConfirmation"));
		assertThat(reservations.count()).isEqualTo(1);
	}
}
