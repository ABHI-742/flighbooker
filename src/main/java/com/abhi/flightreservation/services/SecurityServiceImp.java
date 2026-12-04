package com.abhi.flightreservation.services;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Service;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Service
public class SecurityServiceImp implements SecurityService {

	@Autowired
	AuthenticationManager authenticationManager;

	@Autowired
	SecurityContextRepository securityContextRepository;

	@Override
	public boolean login(String username, String password, HttpServletRequest request, HttpServletResponse response) {
		Authentication result;
		try {
			result = authenticationManager
				.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(username, password));
		} catch (AuthenticationException e) {
			return false;
		}
		// Store the authenticated user in the HTTP session so later requests stay signed in.
		SecurityContext context = SecurityContextHolder.createEmptyContext();
		context.setAuthentication(result);
		SecurityContextHolder.setContext(context);
		securityContextRepository.saveContext(context, request, response);
		return true;
	}
}
