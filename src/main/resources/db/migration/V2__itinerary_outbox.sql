-- Transactional outbox: the booking transaction writes one row per reservation, and a scheduled
-- worker generates and emails the itinerary, retrying with backoff until it is sent or gives up.
create table itinerary_outbox (
    id bigint not null auto_increment,
    reservation_id bigint not null,
    status varchar(16) not null,
    attempts integer not null,
    next_attempt_at datetime(6) not null,
    last_error varchar(500),
    created_at datetime(6) not null,
    sent_at datetime(6),
    primary key (id),
    constraint uk_outbox_reservation unique (reservation_id),
    constraint fk_outbox_reservation foreign key (reservation_id) references reservation (id)
);
create index idx_outbox_due on itinerary_outbox (status, next_attempt_at);

-- ShedLock: when several instances run, only one of them polls the outbox at a time.
create table shedlock (
    name varchar(64) not null,
    lock_until timestamp(3) not null,
    locked_at timestamp(3) not null default current_timestamp(3),
    locked_by varchar(255) not null,
    primary key (name)
);
