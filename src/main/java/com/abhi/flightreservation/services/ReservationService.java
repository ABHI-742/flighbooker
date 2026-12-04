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

	/**
	 * Updates bags and check-in status. The first time a reservation is checked in, a
	 * {@code reservation.checked_in} event is written in the same transaction.
	 */
	Reservation updateCheckIn(Long id, int numberOfBags, Boolean checkedIn);
}
