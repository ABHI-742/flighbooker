package com.abhi.flightreservation.entities;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** One row of the transactional outbox (Flyway V3). Written once, never updated. */
@Entity
@Table(name = "outbox_event")
public class OutboxEvent {

	@Id
	private String id;

	@Column(name = "aggregate_type", nullable = false)
	private String aggregateType;

	@Column(name = "aggregate_id", nullable = false)
	private String aggregateId;

	@Column(name = "message_key", nullable = false)
	private String messageKey;

	@Column(name = "event_type", nullable = false)
	private String eventType;

	@Column(nullable = false, length = 4000)
	private String payload;

	@Column(name = "request_id")
	private String requestId;

	@Column(name = "created_at", nullable = false)
	private LocalDateTime createdAt;

	protected OutboxEvent() {
	}

	public OutboxEvent(String id, String aggregateType, String aggregateId, String messageKey, String eventType,
			String payload, String requestId, LocalDateTime createdAt) {
		this.id = id;
		this.aggregateType = aggregateType;
		this.aggregateId = aggregateId;
		this.messageKey = messageKey;
		this.eventType = eventType;
		this.payload = payload;
		this.requestId = requestId;
		this.createdAt = createdAt;
	}

	public String getId() {
		return id;
	}

	public String getAggregateType() {
		return aggregateType;
	}

	public String getAggregateId() {
		return aggregateId;
	}

	public String getMessageKey() {
		return messageKey;
	}

	public String getEventType() {
		return eventType;
	}

	public String getPayload() {
		return payload;
	}

	public String getRequestId() {
		return requestId;
	}

	public LocalDateTime getCreatedAt() {
		return createdAt;
	}
}
