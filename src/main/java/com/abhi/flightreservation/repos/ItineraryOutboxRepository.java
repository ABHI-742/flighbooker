package com.abhi.flightreservation.repos;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.abhi.flightreservation.entities.ItineraryOutbox;

public interface ItineraryOutboxRepository extends JpaRepository<ItineraryOutbox, Long> {

	List<ItineraryOutbox> findTop20ByStatusAndNextAttemptAtLessThanEqualOrderByIdAsc(String status, LocalDateTime now);

	Optional<ItineraryOutbox> findByReservationId(Long reservationId);

	long countByStatus(String status);
}
