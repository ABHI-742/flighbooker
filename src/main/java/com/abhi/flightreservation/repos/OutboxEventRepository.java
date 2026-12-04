package com.abhi.flightreservation.repos;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.abhi.flightreservation.entities.OutboxEvent;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, String> {

	List<OutboxEvent> findByEventType(String eventType);

	@Modifying
	@Query("delete from OutboxEvent e where e.createdAt < :cutOff")
	int deleteCreatedBefore(@Param("cutOff") LocalDateTime cutOff);
}
