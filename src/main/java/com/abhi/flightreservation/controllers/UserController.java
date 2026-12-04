package com.abhi.flightreservation.controllers;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.HashSet;

import com.abhi.flightreservation.entities.User;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import com.abhi.flightreservation.repos.UserRepository;
import com.abhi.flightreservation.services.SecurityService;




@Controller
public class UserController {


	@Autowired
	private UserRepository userRepository;

	

	@Autowired
	private SecurityService securityService;

	private static final Logger LOGGER = (Logger) LoggerFactory.getLogger(UserController.class);



	@Autowired
	private BCryptPasswordEncoder encoder;
	
	
	/** The registration form may only set these fields; id and roles are never bound from a request. */
	@InitBinder("user")
	void allowOnlyProfileFields(WebDataBinder binder) {
		binder.setAllowedFields("firstName", "lastName", "email", "password");
	}

	@GetMapping("/showReg")
	public String showResgistrationPost()
	{
		LOGGER.info("Inside showRegistrationPage()");
		return "login/registerUser";
	}
	
	@RequestMapping(value="registerUser",method=RequestMethod.POST)
	public String register(@ModelAttribute("user") User user,
			@RequestParam(value = "confirmPassword", required = false) String confirmPassword, ModelMap modelMap)
	{
		LOGGER.info("Inside register() for a new user");
		if (user.getEmail() == null || user.getEmail().isBlank() || user.getPassword() == null
				|| user.getPassword().length() < 8) {
			modelMap.addAttribute("msg", "Enter an email and a password of at least 8 characters.");
			return "login/registerUser";
		}
		if (!user.getPassword().equals(confirmPassword)) {
			modelMap.addAttribute("msg", "The passwords do not match.");
			return "login/registerUser";
		}
		if (userRepository.findByEmail(user.getEmail()) != null) {
			modelMap.addAttribute("msg", "An account with that email already exists.");
			return "login/registerUser";
		}
		// Roles are never taken from the form, so nobody can register themselves as an admin.
		user.setRoles(new HashSet<>());
		user.setPassword(encoder.encode(user.getPassword()));
		userRepository.save(user);
		return "login/login";
	}
	
	@RequestMapping("/showLogin")
	public String showLoginPage()
	{
		LOGGER.info("Inside showLoginPage()");
		return "login/login";
	}
	
	
	
	@RequestMapping(value="login",method=RequestMethod.POST)
	public String login(@RequestParam("email")String email,@RequestParam("password")String password,ModelMap modelMap,
			HttpServletRequest request, HttpServletResponse response)
	{
		boolean loginResponse = securityService.login(email, password, request, response);
		LOGGER.info("Inside login(), success: " + loginResponse);
		if (loginResponse) {
			return "findFlights";
		} else {
			modelMap.addAttribute("msg", "Invalid user name or password .Please try again.");
		}

		return "login/login";


	}

	
}
