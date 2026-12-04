-- Initial schema, matching the JPA entities. Hibernate only validates it (ddl-auto=validate);
-- every later change is a new V<n>__*.sql file.

create table flight (
    id bigint not null auto_increment,
    flight_number varchar(255),
    operating_airlines varchar(255),
    departure_city varchar(255),
    arrival_city varchar(255),
    date_of_departure datetime(6),
    estimated_departure_time datetime(6),
    total_seats integer not null,
    seats_booked integer not null default 0,
    primary key (id),
    constraint ck_flight_seats check (seats_booked >= 0 and seats_booked <= total_seats)
);

-- Flight search filters on these three columns.
create index idx_flight_route_date on flight (departure_city, arrival_city, date_of_departure);

create table passenger (
    id bigint not null auto_increment,
    first_name varchar(255),
    last_name varchar(255),
    middle_name varchar(255),
    email varchar(255),
    phone varchar(255),
    primary key (id)
);

create table reservation (
    id bigint not null auto_increment,
    checked_in bit,
    number_of_bags integer not null,
    flight_id bigint not null,
    passenger_id bigint,
    booking_reference varchar(36) not null,
    primary key (id),
    constraint uk_reservation_passenger unique (passenger_id),
    constraint uk_reservation_booking_reference unique (booking_reference),
    constraint fk_reservation_flight foreign key (flight_id) references flight (id),
    constraint fk_reservation_passenger foreign key (passenger_id) references passenger (id)
);

create table role (
    id bigint not null auto_increment,
    name varchar(255),
    primary key (id)
);

create table user (
    id bigint not null auto_increment,
    first_name varchar(255),
    last_name varchar(255),
    email varchar(255),
    password varchar(255),
    primary key (id),
    constraint uk_user_email unique (email)
);

create table user_role (
    user_id bigint not null,
    role_id bigint not null,
    primary key (role_id, user_id),
    constraint fk_user_role_role foreign key (role_id) references role (id),
    constraint fk_user_role_user foreign key (user_id) references user (id)
);
