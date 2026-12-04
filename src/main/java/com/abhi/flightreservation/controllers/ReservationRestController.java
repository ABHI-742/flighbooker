package com.abhi.flightreservation.controllers;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.abhi.flightreservation.dto.ReservationUpdateRequest;
import com.abhi.flightreservation.entities.Reservation;
import com.abhi.flightreservation.repos.ReservationRepository;
import com.abhi.flightreservation.services.ReservationService;
import com.abhi.flightreservation.util.PDFGenerator;

@RestController
public class ReservationRestController {

	@Autowired
	ReservationRepository reservationRepository;

	@Autowired
	ReservationService reservationService;

	@Autowired
	PDFGenerator pdfGenerator;

	private static final Logger LOGGER = LoggerFactory.getLogger(ReservationRestController.class);

	@RequestMapping("/reservations/{id}")
	public Reservation findReservation(@PathVariable("id") Long id) {
		LOGGER.info("Inside findReservation() for id: {}", id);
		return reservationRepository.findById(id)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Reservation not found"));
	}

	@RequestMapping("/reservations")
	public Reservation updateReservation(@RequestBody ReservationUpdateRequest request) {
		LOGGER.info("Inside updateReservation() for reservation {}", request.getId());
		return reservationService.updateCheckIn(request.getId(), request.getNumberOfBags(), request.getCheckedIn());
	}

	/**
	 * The itinerary PDF, for notification-hub to attach to the confirmation email. Only callers with
	 * the shared service token reach it (see SecurityConfiguration); flighbooker stays the one owner of
	 * itinerary content.
	 */
	@GetMapping(value = "/internal/reservations/{id}/itinerary.pdf", produces = MediaType.APPLICATION_PDF_VALUE)
	public ResponseEntity<byte[]> itinerary(@PathVariable("id") Long id) {
		Reservation reservation = reservationRepository.findById(id)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Reservation not found"));
		return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).body(pdfGenerator.itinerary(reservation));
	}
}
