package com.abhi.flightreservation.repos;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.abhi.flightreservation.entities.Reservation;

public interface ReservationRepository extends JpaRepository<Reservation, Long> {

	Optional<Reservation> findByBookingReference(String bookingReference);

	long countByFlightId(Long flightId);
}
