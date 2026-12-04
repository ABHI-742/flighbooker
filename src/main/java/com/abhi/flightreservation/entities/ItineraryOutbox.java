package com.abhi.flightreservation.entities;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** One itinerary email waiting to be sent, written in the same transaction as its reservation. */
@Entity
@Table(name = "itinerary_outbox")
public class ItineraryOutbox extends AbstractEntity {

	public static final String PENDING = "PENDING";
	public static final String SENT = "SENT";
	public static final String FAILED = "FAILED";

	@Column(name = "reservation_id", nullable = false, unique = true)
	private Long reservationId;

	@Column(nullable = false, length = 16)
	private String status = PENDING;

	@Column(nullable = false)
	private int attempts;

	@Column(name = "next_attempt_at", nullable = false)
	private LocalDateTime nextAttemptAt;

	@Column(name = "last_error", length = 500)
	private String lastError;

	@Column(name = "created_at", nullable = false)
	private LocalDateTime createdAt;

	@Column(name = "sent_at")
	private LocalDateTime sentAt;

	public static ItineraryOutbox forReservation(Long reservationId, LocalDateTime now) {
		ItineraryOutbox row = new ItineraryOutbox();
		row.reservationId = reservationId;
		row.createdAt = now;
		row.nextAttemptAt = now;
		return row;
	}

	public Long getReservationId() {
		return reservationId;
	}

	public String getStatus() {
		return status;
	}

	public void setStatus(String status) {
		this.status = status;
	}

	public int getAttempts() {
		return attempts;
	}

	public void setAttempts(int attempts) {
		this.attempts = attempts;
	}

	public LocalDateTime getNextAttemptAt() {
		return nextAttemptAt;
	}

	public void setNextAttemptAt(LocalDateTime nextAttemptAt) {
		this.nextAttemptAt = nextAttemptAt;
	}

	public String getLastError() {
		return lastError;
	}

	public void setLastError(String lastError) {
		this.lastError = lastError;
	}

	public LocalDateTime getCreatedAt() {
		return createdAt;
	}

	public LocalDateTime getSentAt() {
		return sentAt;
	}

	public void setSentAt(LocalDateTime sentAt) {
		this.sentAt = sentAt;
	}
}
