package com.abhi.flightreservation.services;

import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import com.abhi.flightreservation.dto.ReservationRequest;
import com.abhi.flightreservation.entities.Flight;
import com.abhi.flightreservation.entities.Passenger;
import com.abhi.flightreservation.entities.Reservation;
import com.abhi.flightreservation.repos.FlightRepository;
import com.abhi.flightreservation.repos.PassengerRepository;
import com.abhi.flightreservation.repos.ReservationRepository;

/**
 * Booking in one transaction:
 * <ol>
 * <li>A repeated booking token returns the reservation it already created.</li>
 * <li>One seat is taken with a conditional UPDATE; if none are left the booking is refused.</li>
 * <li>The passenger and reservation are saved.</li>
 * <li>Only after the commit, the itinerary is generated and emailed on a background thread, so a
 * slow or failing mail server never delays or undoes a booking, and a rolled-back booking never
 * sends an email.</li>
 * </ol>
 */
@Service
public class ReservationServiceImpl implements ReservationService {

	private static final Logger LOGGER = LoggerFactory.getLogger(ReservationServiceImpl.class);

	@Autowired
	FlightRepository flightRepository;

	@Autowired
	PassengerRepository passengerRepository;

	@Autowired
	ReservationRepository reservationRepository;

	@Autowired
	ItineraryNotifier itineraryNotifier;

	@Override
	@Transactional
	public Reservation bookFlight(ReservationRequest request) {
		String reference = request.getBookingToken() == null || request.getBookingToken().isBlank()
				? UUID.randomUUID().toString()
				: request.getBookingToken();

		Optional<Reservation> existing = reservationRepository.findByBookingReference(reference);
		if (existing.isPresent()) {
			LOGGER.info("Repeated booking token; returning reservation {}", existing.get().getId());
			return existing.get();
		}

		Long flightId = request.getFlightId();
		Flight flight = flightRepository.findById(flightId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Flight not found"));
		if (flightRepository.reserveSeat(flightId) == 0) {
			throw new FlightFullException(flightId);
		}

		Passenger passenger = new Passenger();
		passenger.setFirstName(request.getPassengerFirstName());
		passenger.setLastName(request.getPassengerLastName());
		passenger.setPhone(request.getPassengerPhone());
		passenger.setEmail(request.getPassengerEmail());
		Passenger savedPassenger = passengerRepository.save(passenger);

		Reservation reservation = new Reservation();
		reservation.setFlight(flight);
		reservation.setPassenger(savedPassenger);
		reservation.setCheckedIn(false);
		reservation.setBookingReference(reference);
		// If two identical submits race past the check above, the unique booking reference makes
		// this insert fail for one of them, which rolls back its seat as well.
		Reservation savedReservation = reservationRepository.save(reservation);

		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override
			public void afterCommit() {
				itineraryNotifier.sendItinerary(savedReservation);
			}
		});
		return savedReservation;
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<Reservation> findByBookingReference(String bookingReference) {
		return reservationRepository.findByBookingReference(bookingReference);
	}
}
