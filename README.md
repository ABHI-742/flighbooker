# Flight Reservation

A Spring Boot web app for searching flights, booking a seat and emailing the passenger a PDF itinerary, plus a small REST API that check-in staff use to look up reservations and record bags and check-in.

## Features

- Register and log in (passwords hashed with BCrypt)
- Search flights by origin, destination and date, with seats left on each
- Book a seat for a passenger; full flights refuse bookings, and a repeated submit books only once
- The itinerary PDF (iText) is emailed through a transactional outbox with retries and backoff, so no booking's email is silently lost
- Check-in REST API: `GET /reservations/{id}` and `POST /reservations` (bags, checked-in flag)
- Prometheus metrics (bookings, emails, outbox backlog, request latency) and a provisioned Grafana dashboard
- A request ID on every response and every log line
- Health probes at `/flightreservation/livez` and `/flightreservation/readyz` on the app port; full Actuator health on the internal management port
- `docker compose up` starts MySQL and the app; `--profile monitoring` adds Prometheus and Grafana

No payment is taken: this is a demo booking system, so the booking form collects no card details.

## Architecture

```mermaid
flowchart LR
    U([Traveller<br/>browser]) -->|forms + session cookie| SEC
    S([Check-in staff]) -->|REST + HTTP Basic| SEC
    subgraph APP["Spring Boot app"]
        RID[Request ID filter]
        SEC[Spring Security<br/>CSRF, roles]
        MVC[Thymeleaf controllers<br/>users, flights, booking]
        REST[Reservation REST API]
        SVC[ReservationService<br/>one transaction]
        WORK[ItineraryOutboxWorker<br/>every 5 s, ShedLock]
        PDF[iText itinerary]
        MAIL[JavaMail]
        PROBE["/livez, /readyz<br/>app port"]
        ACT[Actuator, port 9081<br/>health, prometheus]
    end
    RID --> SEC
    LB([Load balancer /<br/>orchestrator]) -.->|probes| PROBE
    PROM[(Prometheus)] -.->|scrape| ACT
    GRAF[Grafana] --> PROM
    SEC --> MVC --> SVC
    SEC --> REST --> DB
    SVC -->|"token check, seat UPDATE,<br/>passenger, reservation, outbox row"| DB[(MySQL<br/>schema by Flyway)]
    WORK -->|due outbox rows| DB
    WORK --> PDF --> MAIL --> SMTP[(SMTP server)]
    PROBE -.-> DB
```

A booking is one transaction:

1. If the form's booking token was already used, the existing reservation is returned.
2. One seat is taken with a single conditional `UPDATE`. If none are left, the booking is refused.
3. The passenger and reservation rows are saved, together with an `itinerary_outbox` row.
4. The commit makes all of it durable at once. The email is sent later by the outbox worker.

## Access

| Area | Who can use it |
| --- | --- |
| Home, registration, login, CSS | Anyone |
| Flight search and booking | Signed-in users (anonymous visitors are sent to the login page) |
| Check-in REST API (`/reservations/**`) | Users with the `ADMIN` role, over HTTP Basic |
| `/livez`, `/readyz` (app port) | Anyone (status only) |
| Actuator: `/actuator/health`, `/actuator/prometheus` | Only on the management port (9081), which Docker Compose keeps on its internal network |

## Design decisions

- **Two ways in, one security config.** Browser pages use a session and form login with CSRF tokens; the check-in API is stateless and authenticates every request with HTTP Basic, so it needs no CSRF token. Both share the same users and roles.
- **Roles never come from the client.** Registration binds only the fields it expects, so a form that adds `roles[0]=ADMIN` is ignored. Admins are granted in the database (`role` and `user_role`).
- **No overselling, without holding locks.** Taking a seat is one statement: `UPDATE flight SET seats_booked = seats_booked + 1 WHERE id = ? AND seats_booked < total_seats`. The database locks the row for that statement, so when one seat is left, exactly one booking gets "1 row updated" and the others get 0 and are told the flight is full. There is no read-then-write gap and no lock held while the user fills in the form. A `CHECK` constraint backs this up in the schema. A test fires 10 bookings at a 3-seat flight at once: exactly 3 succeed.
- **A double click books once.** Each booking form carries a one-time token, stored as the reservation's unique `booking_reference`. A repeated submit finds the existing reservation and returns it. If two identical submits race, the unique index rejects the second insert, its transaction rolls back (including its seat), and it shows the first reservation instead.
- **Every booking gets its email, and the email never undoes a booking (transactional outbox).** The booking transaction also inserts one `itinerary_outbox` row, so the booking and the promise to email it commit or roll back together. A scheduled worker picks up due rows every 5 seconds, builds the PDF and sends it. On failure it retries with exponential backoff (30 s, doubling, capped at 1 hour), and after 6 attempts marks the row `FAILED` for a person to look at. The worker holds a [ShedLock](https://github.com/lukas-krecan/ShedLock) database lock, so with several app instances only one sends at a time. Delivery is at least once: if the app stops between sending and marking the row `SENT`, that email goes out twice, which is better than not at all for an itinerary.
- **Measured, not guessed.** Micrometer exports booking outcomes (`flight_bookings_total{outcome=booked|repeat|full}`), email outcomes (`itinerary_emails_total{outcome=sent|retry|failed}`), the outbox backlog (`itinerary_outbox_pending`) and request latency histograms (p50/p95/p99 per endpoint). Metrics are served only on a separate management port that Compose doesn't publish; if Actuator is ever configured to share the app port, the security rules still require an admin for them.
- **One ID per request.** A filter puts a request ID in the logging context and the `X-Request-Id` response header. A well-formed incoming `X-Request-Id` (letters, digits and dashes, up to 64) is reused, so a request can be followed from a proxy into these logs.
- **The schema is versioned.** [Flyway](https://flywaydb.org/) creates and changes tables from the SQL files in [`db/migration`](src/main/resources/db/migration). Hibernate only checks the schema matches the entities and never changes it. The tests build their database from the same migrations.
- **Health checks reveal only UP or DOWN.** `/livez` and `/readyz` are served on the app port, so a load balancer can reach them without the management port; readiness checks the database. Mail is left out on purpose: bookings work without it, so a mail outage shouldn't take the app out of the load balancer. The outbox backlog metric shows a mail outage instead.
- **No card data.** The original form collected card numbers it never used; they were removed instead of stored.
- **Secrets stay out of the repo and the logs.** Database and mail credentials come from environment variables, and passwords and passenger contact details are not logged.

## Tests

```bash
./mvnw test
```

22 tests, run on every push by GitHub Actions. They use H2, so no MySQL or mail server is needed:

- the check-in API refuses anonymous callers (401) and users without `ADMIN` (403), and admins get 404 for an unknown reservation
- booking pages redirect anonymous visitors to the login page
- a wrong password shows a message instead of an error page
- forms without a CSRF token are refused
- registration ignores roles sent by the client, rejects mismatched passwords, and the new user can log in
- a flight takes many reservations, and the booking form carries a one-time token
- submitting the same form twice books one seat
- a full flight refuses the booking
- 10 simultaneous bookings for a 3-seat flight: exactly 3 succeed and 7 are refused
- each booking queues exactly one itinerary email, even when the form is submitted twice
- the outbox worker sends the itinerary and marks it sent; a failing mail server is retried with backoff, then given up on
- every response carries a request ID, and a valid incoming one is reused
- bookings are counted in the metrics, which need an admin when Actuator shares the app port
- health checks and the `/livez` and `/readyz` probes are public and show only the status, and the schema comes from the Flyway migrations

### Load test

[`loadtest/booking.js`](loadtest/booking.js) is a [k6](https://k6.io) script for the browser flow. Each virtual user registers once and signs in; then, at a constant arrival rate for 60 seconds, 60% of iterations search for flights and 40% open the booking form and submit it (CSRF token and one-time booking token included). Every booking goes to the same flight, which is the worst case for the seat `UPDATE`.

| Rate | Requests | Failed | Search p50 / p95 / p99 | Booking form p50 / p95 / p99 | Book (`POST`) p50 / p95 / p99 |
| --- | --- | --- | --- | --- | --- |
| 20 iterations/s | 1,757 | 0 | 8.2 / 18.7 / 28.9 ms | 9.2 / 21.2 / 26.5 ms | 24.8 / 50.9 / 64.9 ms |
| 50 iterations/s | 4,288 | 0 | 5.8 / 122 / 273 ms | 6.7 / 109 / 260 ms | 37.5 / 610 / 766 ms |

Measured on 2026-12-04 with the Docker Compose stack (app, MySQL 8, Prometheus, Grafana) and k6 0.54 on the same Compose network, all on one Windows 11 laptop. After both runs, `seats_booked` and the reservation count were both 1,718, with one outbox row per reservation. No SMTP server was running, so every outbox row was still being retried with backoff, as designed.

At 50 iterations/s the medians stay low, but the tail grows tenfold, most for bookings. That is consistent with every booking queueing on the one flight row's lock while the outbox worker retries its backlog, but it hasn't been profiled. These numbers are a baseline from one machine, not production capacity.

The load test also found a real bug: flight search used a native query on table `Flight`, but MySQL on Linux treats table names as case-sensitive and Flyway creates `flight`, so search failed in the Docker deployment while the H2 tests passed. The query now uses the real table name.

## Tech stack

Java 17, Spring Boot 3.3, Spring Security 6, Spring Data JPA (Hibernate), MySQL, Flyway, ShedLock, Micrometer and Prometheus, Grafana, Thymeleaf, iText 5, JavaMail, Docker. Tests use JUnit 5, MockMvc and an in-memory H2 database; load tests use k6.

## Run locally

**With Docker Compose** (MySQL and the app):

```bash
cp .env.example .env    # set DB_PASSWORD; MAIL_USERNAME and MAIL_PASSWORD are optional
docker compose up --build
curl http://localhost:8081/flightreservation/readyz
```

Add `--profile monitoring` to start Prometheus (http://localhost:9090) and Grafana (http://localhost:3000, "Flight Reservation" dashboard, read-only anonymous access). Both listen on localhost only.

**Without Docker for the app:** create an empty MySQL database named `reservation`, export the variables from [`.env.example`](.env.example), and run `./mvnw spring-boot:run`. Flyway creates the tables on start-up. A database left over from an older version of this app (tables made by Hibernate's `ddl-auto`) has no Flyway history, so Flyway stops with an error instead of guessing; start from an empty database.

Without mail settings, bookings still work; their emails wait in the outbox and are retried. For Gmail, use an app password.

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

- No admin screens: flights and roles are managed in the database, and `FAILED` outbox rows are requeued in SQL
- Flight search matches city codes exactly
- One passenger per booking, and no seat selection or cancellations
- Itinerary emails are at least once: a crash at the wrong moment can send one twice
- Metrics and logs only; no distributed tracing
- Load figures come from one laptop
