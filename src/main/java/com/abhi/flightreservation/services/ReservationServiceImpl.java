package com.abhi.flightreservation.services;

import java.util.Optional;
import java.util.UUID;

import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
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
 * <li>The passenger and reservation are saved, with a {@code reservation.confirmed} outbox event.</li>
 * </ol>
 * The event commits or rolls back with the booking. Debezium publishes it to Kafka and
 * notification-hub emails the itinerary, retrying on its side, so a slow or failing mail server never
 * affects a booking and a rolled-back booking never sends an email.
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
	ReservationEvents reservationEvents;

	@Autowired
	MeterRegistry meterRegistry;

	private void count(String outcome) {
		meterRegistry.counter("flight.bookings", "outcome", outcome).increment();
	}

	@Override
	@Transactional
	public Reservation bookFlight(ReservationRequest request) {
		String reference = request.getBookingToken() == null || request.getBookingToken().isBlank()
				? UUID.randomUUID().toString()
				: request.getBookingToken();

		Optional<Reservation> existing = reservationRepository.findByBookingReference(reference);
		if (existing.isPresent()) {
			LOGGER.info("Repeated booking token; returning reservation {}", existing.get().getId());
			count("repeat");
			return existing.get();
		}

		Long flightId = request.getFlightId();
		Flight flight = flightRepository.findById(flightId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Flight not found"));
		if (flightRepository.reserveSeat(flightId) == 0) {
			count("full");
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

		reservationEvents.confirmed(savedReservation);
		count("booked");
		return savedReservation;
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<Reservation> findByBookingReference(String bookingReference) {
		return reservationRepository.findByBookingReference(bookingReference);
	}

	@Override
	@Transactional
	public Reservation updateCheckIn(Long id, int numberOfBags, Boolean checkedIn) {
		Reservation reservation = reservationRepository.findById(id)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Reservation not found"));
		boolean firstCheckIn = Boolean.TRUE.equals(checkedIn) && !Boolean.TRUE.equals(reservation.getCheckedIn());
		reservation.setNumberOfBags(numberOfBags);
		reservation.setCheckedIn(checkedIn);
		Reservation saved = reservationRepository.save(reservation);
		if (firstCheckIn) {
			reservationEvents.checkedIn(saved);
		}
		return saved;
	}
}
