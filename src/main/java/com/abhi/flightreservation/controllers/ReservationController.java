package com.abhi.flightreservation.controllers;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import com.abhi.flightreservation.dto.ReservationRequest;
import com.abhi.flightreservation.entities.Flight;
import com.abhi.flightreservation.entities.Reservation;
import com.abhi.flightreservation.repos.FlightRepository;
import com.abhi.flightreservation.services.FlightFullException;
import com.abhi.flightreservation.services.ReservationService;

@Controller
public class ReservationController {

	@Autowired
	FlightRepository flightRepository;

	@Autowired
	ReservationService reservationService;

	private static final Logger LOGGER = LoggerFactory.getLogger(ReservationController.class);

	@RequestMapping("/showCompleteReservation")
	public String showCompleteReservation(@RequestParam("flightId") Long flightId, ModelMap modelMap) {
		LOGGER.info("showCompleteReservation() invoked with the Flight Id: " + flightId);
		Flight flight = flightRepository.findById(flightId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Flight not found"));
		modelMap.addAttribute("flight", flight);
		// A fresh token per form: submitting this form twice books one seat, not two.
		modelMap.addAttribute("bookingToken", UUID.randomUUID().toString());
		return "completeReservation";

	}

	@RequestMapping(value = "/completeReservation")
	public String completeReservation(ReservationRequest request, ModelMap modelMap) {
		LOGGER.info("completeReservation()  " + request);

		Reservation reservation;
		try {
			reservation = reservationService.bookFlight(request);
		} catch (FlightFullException e) {
			modelMap.addAttribute("msg", "Sorry, this flight is full. Please choose another flight.");
			return "reservationConfirmation";
		} catch (DataIntegrityViolationException e) {
			// The same form was submitted twice at the same moment and the other request won.
			reservation = reservationService.findByBookingReference(request.getBookingToken())
				.orElseThrow(() -> e);
		}
		modelMap.addAttribute("msg", "Reservation created successfully and the id is " + reservation.getId());
		modelMap.addAttribute("reference", reservation.getBookingReference());
		return "reservationConfirmation";

	}
}
