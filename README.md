# Flight Reservation

A Spring Boot web app for searching flights, booking a seat and emailing the passenger a PDF itinerary, plus a small REST API that check-in staff use to look up reservations and record bags and check-in.

## Features

- Register and log in (passwords hashed with BCrypt)
- Search flights by origin, destination and date, with seats left on each
- Book a seat for a passenger; full flights refuse bookings, and a repeated submit books only once
- An itinerary PDF is generated with iText and emailed in the background
- Check-in REST API: `GET /reservations/{id}` and `POST /reservations` (bags, checked-in flag)
- Health checks at `/actuator/health`, with `/liveness` and `/readiness` probes
- `docker compose up` starts MySQL and the app

No payment is taken: this is a demo booking system, so the booking form collects no card details.

## Architecture

```mermaid
flowchart LR
    U([Traveller<br/>browser]) -->|forms + session cookie| SEC
    S([Check-in staff]) -->|REST + HTTP Basic| SEC
    subgraph APP["Spring Boot app"]
        SEC[Spring Security<br/>CSRF, roles]
        MVC[Thymeleaf controllers<br/>users, flights, booking]
        REST[Reservation REST API]
        SVC[ReservationService<br/>one transaction]
        NOTE[ItineraryNotifier<br/>async, after commit]
        PDF[iText itinerary]
        MAIL[JavaMail]
        HEALTH[Actuator<br/>liveness, readiness]
    end
    LB([Load balancer /<br/>orchestrator]) -.->|probes| HEALTH
    SEC --> MVC --> SVC
    SEC --> REST --> DB
    SVC -->|"token check, seat UPDATE,<br/>passenger + reservation"| DB[(MySQL<br/>schema by Flyway)]
    SVC -.->|after commit| NOTE --> PDF --> MAIL --> SMTP[(SMTP server)]
    HEALTH -.-> DB
```

A booking is one transaction:

1. If the form's booking token was already used, the existing reservation is returned.
2. One seat is taken with a single conditional `UPDATE`. If none are left, the booking is refused.
3. The passenger and reservation rows are saved.
4. After the commit, the itinerary is generated and emailed on a background thread.

## Access

| Area | Who can use it |
| --- | --- |
| Home, registration, login, CSS | Anyone |
| Flight search and booking | Signed-in users (anonymous visitors are sent to the login page) |
| Check-in REST API (`/reservations/**`) | Users with the `ADMIN` role, over HTTP Basic |

## Design decisions

- **Two ways in, one security config.** Browser pages use a session and form login with CSRF tokens; the check-in API is stateless and authenticates every request with HTTP Basic, so it needs no CSRF token. Both share the same users and roles.
- **Roles never come from the client.** Registration binds only the fields it expects, so a form that adds `roles[0]=ADMIN` is ignored. Admins are granted in the database (`role` and `user_role`).
- **No overselling, without holding locks.** Taking a seat is one statement: `UPDATE flight SET seats_booked = seats_booked + 1 WHERE id = ? AND seats_booked < total_seats`. The database locks the row for that statement, so when one seat is left, exactly one booking gets "1 row updated" and the others get 0 and are told the flight is full. There is no read-then-write gap and no lock held while the user fills in the form. A `CHECK` constraint backs this up in the schema. A test fires 10 bookings at a 3-seat flight at once: exactly 3 succeed.
- **A double click books once.** Each booking form carries a one-time token, stored as the reservation's unique `booking_reference`. A repeated submit finds the existing reservation and returns it. If two identical submits race, the unique index rejects the second insert, its transaction rolls back (including its seat), and it shows the first reservation instead.
- **The email is off the request path and never undoes a booking.** The itinerary is generated and sent on a background thread, only after the booking commits. A slow mail server doesn't slow the booking, a mail outage doesn't fail it, and a booking that rolled back never sends an email. The trade-off: the email is best effort. If the app stops before sending, nothing retries it. An outbox table and a worker would make it durable.
- **The schema is versioned.** [Flyway](https://flywaydb.org/) creates and changes tables from the SQL files in [`db/migration`](src/main/resources/db/migration). Hibernate only checks the schema matches the entities and never changes it. The tests build their database from the same migrations.
- **Health checks reveal only UP or DOWN.** Readiness checks the database. Mail is left out on purpose: bookings work without it, so a mail outage shouldn't take the app out of the load balancer.
- **No card data.** The original form collected card numbers it never used; they were removed instead of stored.
- **Secrets stay out of the repo and the logs.** Database and mail credentials come from environment variables, and passwords and passenger contact details are not logged.

## Tests

```bash
./mvnw test
```

17 tests, run on every push by GitHub Actions. They use H2, so no MySQL or mail server is needed:

- the check-in API refuses anonymous callers (401) and users without `ADMIN` (403), and admins get 404 for an unknown reservation
- booking pages redirect anonymous visitors to the login page
- a wrong password shows a message instead of an error page
- forms without a CSRF token are refused
- registration ignores roles sent by the client, rejects mismatched passwords, and the new user can log in
- a signed-in user can book even when the itinerary email fails
- a flight takes many reservations, and the booking form carries a one-time token
- submitting the same form twice books one seat
- a full flight refuses the booking
- 10 simultaneous bookings for a 3-seat flight: exactly 3 succeed and 7 are refused
- health checks are public and show only the status, and the schema comes from the Flyway migrations

## Tech stack

Java 17, Spring Boot 3.3, Spring Security 6, Spring Data JPA (Hibernate), MySQL, Thymeleaf, iText 5, JavaMail. Tests use JUnit 5, MockMvc and an in-memory H2 database.

## Run locally

**With Docker Compose** (MySQL and the app):

```bash
cp .env.example .env    # set DB_PASSWORD; MAIL_USERNAME and MAIL_PASSWORD are optional
docker compose up --build
```

**Without Docker for the app:** create an empty MySQL database named `reservation`, export the variables from [`.env.example`](.env.example), and run `./mvnw spring-boot:run`. Flyway creates the tables on start-up. A database left over from an older version of this app (tables made by Hibernate's `ddl-auto`) has no Flyway history, so Flyway stops with an error instead of guessing; start from an empty database.

Without mail settings, bookings still work and the email step logs an error. For Gmail, use an app password.

Open http://localhost:8081/flightreservation/ and add flights to search for:

```sql
insert into flight (flight_number, operating_airlines, departure_city, arrival_city, date_of_departure, estimated_departure_time, total_seats)
values ('AA1', 'American Airlines', 'AUS', 'NYC', '2026-02-05', '2026-02-05 03:14:07', 150);
```

Calling the check-in API as an admin:

```bash
curl -u agent@example.com:password http://localhost:8081/flightreservation/reservations/1
```

## Limitations

- No admin screens: flights and roles are managed in the database
- Flight search matches city codes exactly
- The itinerary email is best effort: it isn't retried if the app stops before sending it
- One passenger per booking, and no seat selection or cancellations
- No metrics or tracing yet, only logs and health checks
