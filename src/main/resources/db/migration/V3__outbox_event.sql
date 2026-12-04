-- Generic transactional outbox, read by Debezium from the binlog and published to Kafka (topic
-- flight.events, keyed by message_key) for notification-hub, which now sends the itinerary emails.
-- It replaces itinerary_outbox and its polling worker. itinerary_outbox is kept, unused, so the send
-- history stays queryable; rows still PENDING when this migration runs are not emailed by the hub.
create table outbox_event (
    id varchar(36) not null,
    aggregate_type varchar(32) not null,
    aggregate_id varchar(64) not null,
    -- Kafka message key: the reservation id, so one reservation's events stay in order.
    message_key varchar(64) not null,
    event_type varchar(64) not null,
    -- The full event envelope as JSON (see notification-hub's schemas).
    payload varchar(4000) not null,
    request_id varchar(64),
    created_at datetime(6) not null,
    primary key (id)
);
create index idx_outbox_created on outbox_event (created_at);
