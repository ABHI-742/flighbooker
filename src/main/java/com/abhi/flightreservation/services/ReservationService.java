package com.abhi.flightreservation.services;

import java.util.Optional;

import com.abhi.flightreservation.dto.ReservationRequest;
import com.abhi.flightreservation.entities.Reservation;

public interface ReservationService {

	/**
	 * Books one seat. Repeating a request with the same booking token returns the first reservation.
	 *
	 * @throws FlightFullException if no seats are left
	 */
	Reservation bookFlight(ReservationRequest request);

	Optional<Reservation> findByBookingReference(String bookingReference);
}
