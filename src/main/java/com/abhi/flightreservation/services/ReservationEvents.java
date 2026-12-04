package com.abhi.flightreservation.services;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.abhi.flightreservation.config.RequestIdFilter;
import com.abhi.flightreservation.entities.Flight;
import com.abhi.flightreservation.entities.OutboxEvent;
import com.abhi.flightreservation.entities.Reservation;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.persistence.EntityManager;

/**
 * Writes reservation events to the transactional outbox. Each method must run inside the transaction
 * that changes the reservation ({@link Propagation#MANDATORY} enforces it), so the event commits or
 * rolls back with the booking. Debezium publishes the row to Kafka and notification-hub sends the
 * email; flighbooker no longer talks to a mail server.
 *
 * <p>The payload follows notification-hub's event contract, which the contract test checks against a
 * copy of its JSON Schemas.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class ReservationEvents {

	static final String SOURCE = "flighbooker";

	private final EntityManager entityManager;
	private final ObjectMapper mapper;
	private final MeterRegistry meterRegistry;

	public ReservationEvents(EntityManager entityManager, ObjectMapper mapper, MeterRegistry meterRegistry) {
		this.entityManager = entityManager;
		this.mapper = mapper;
		this.meterRegistry = meterRegistry;
	}

	public void confirmed(Reservation reservation) {
		Flight flight = reservation.getFlight();
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("reservationId", reservation.getId());
		data.put("bookingReference", reservation.getBookingReference());
		data.put("passengerEmail", reservation.getPassenger().getEmail());
		data.put("passengerFirstName", reservation.getPassenger().getFirstName());
		data.put("flightNumber", flight.getFlightNumber());
		data.put("airline", flight.getOperatingAirlines());
		data.put("departureCity", flight.getDepartureCity());
		data.put("arrivalCity", flight.getArrivalCity());
		data.put("departureDate", flight.getDateOfDeparture() == null ? null
				: new java.text.SimpleDateFormat("yyyy-MM-dd").format(flight.getDateOfDeparture()));
		write("reservation.confirmed", reservation, data);
	}

	public void checkedIn(Reservation reservation) {
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("reservationId", reservation.getId());
		data.put("passengerEmail", reservation.getPassenger().getEmail());
		data.put("passengerFirstName", reservation.getPassenger().getFirstName());
		data.put("flightNumber", reservation.getFlight().getFlightNumber());
		data.put("numberOfBags", reservation.getNumberOfBags());
		write("reservation.checked_in", reservation, data);
	}

	private void write(String type, Reservation reservation, Map<String, Object> data) {
		UUID eventId = UUID.randomUUID();
		String requestId = MDC.get(RequestIdFilter.MDC_KEY);
		Map<String, Object> envelope = new LinkedHashMap<>();
		envelope.put("eventId", eventId.toString());
		envelope.put("type", type);
		envelope.put("version", 1);
		envelope.put("occurredAt", Instant.now().toString());
		envelope.put("source", SOURCE);
		envelope.put("aggregateId", String.valueOf(reservation.getId()));
		envelope.put("requestId", requestId);
		envelope.put("data", data);
		String payload;
		try {
			payload = mapper.writeValueAsString(envelope);
		}
		catch (JsonProcessingException e) {
			throw new IllegalStateException("Could not serialise " + type, e);
		}
		String id = String.valueOf(reservation.getId());
		entityManager.persist(new OutboxEvent(eventId.toString(), "reservation", id, id, type, payload, requestId,
				LocalDateTime.now(ZoneOffset.UTC)));
		// Counted only once the booking commits, so rolled-back bookings are not counted.
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override
			public void afterCommit() {
				meterRegistry.counter("outbox.events", "type", type).increment();
			}
		});
	}
}
