package com.abhi.flightreservation.services;

import java.util.Collections;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.abhi.flightreservation.entities.Role;
import com.abhi.flightreservation.entities.User;
import com.abhi.flightreservation.repos.UserRepository;

@Service
public class UserDetailsServiceImp implements UserDetailsService {

	@Autowired
	UserRepository userRepository;

	@Override
	@Transactional(readOnly = true)
	public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {

		User user = userRepository.findByEmail(username);
		if (user == null) {
			throw new UsernameNotFoundException("User not found for email " + username);
		}

		
		// Copy the role names while the session is open (roles load lazily). A newly registered user
		// has no roles, and Spring Security rejects a null authority list.
		java.util.List<SimpleGrantedAuthority> authorities = user.getRoles() == null ? java.util.List.of()
				: user.getRoles().stream().map(role -> new SimpleGrantedAuthority(role.getName())).toList();
		return new org.springframework.security.core.userdetails.User(user.getEmail(), user.getPassword(),
				authorities);
	}


}
