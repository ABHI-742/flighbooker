# Flight Reservation

A Spring Boot web app for searching flights and booking a seat, plus a small REST API that check-in staff use to look up reservations and record bags and check-in. Bookings and check-ins are published as events through a transactional outbox. [notification-hub](https://github.com/ABHI-742/notification-hub) reads them through Debezium and Kafka, and emails the passenger the PDF itinerary.

## Features

- Register and log in (passwords hashed with BCrypt)
- Search flights by origin, destination and date, with seats left on each
- Book a seat for a passenger; full flights refuse bookings, and a repeated submit books only once
- Every booking writes a `reservation.confirmed` event, and the first check-in writes `reservation.checked_in`, in the same transaction as the change (transactional outbox)
- Check-in REST API: `GET /reservations/{id}` and `POST /reservations` (bags, checked-in flag)
- An internal endpoint that serves the itinerary PDF (iText) to notification-hub, protected by a shared service token
- Prometheus metrics (bookings, outbox events, request latency) and a provisioned Grafana dashboard
- A request ID on every response and every log line, carried into each event so a notification can be traced back to its request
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
        SEC[Spring Security<br/>CSRF, roles, service token]
        MVC[Thymeleaf controllers<br/>users, flights, booking]
        REST[Reservation REST API]
        SVC[ReservationService<br/>one transaction]
        INT["/internal/reservations/{id}/itinerary.pdf"]
        PDF[iText itinerary]
        PROBE["/livez, /readyz<br/>app port"]
        ACT[Actuator, port 9081<br/>health, prometheus]
    end
    RID --> SEC
    LB([Load balancer /<br/>orchestrator]) -.->|probes| PROBE
    PROM[(Prometheus)] -.->|scrape| ACT
    GRAF[Grafana] --> PROM
    SEC --> MVC --> SVC
    SEC --> REST --> SVC
    SVC -->|"seat UPDATE, passenger,<br/>reservation, outbox_event row"| DB[(MySQL<br/>schema by Flyway)]
    DB -->|binlog| DBZ[Debezium] --> K[(Kafka<br/>flight.events)] --> HUB[notification-hub]
    HUB -->|X-Service-Token| SEC
    SEC --> INT --> PDF
    HUB --> SMTP[(SMTP)]
    PROBE -.-> DB
```

A booking is one transaction:

1. If the form's booking token was already used, the existing reservation is returned.
2. One seat is taken with a single conditional `UPDATE`. If none are left, the booking is refused.
3. The passenger and reservation rows are saved, together with an `outbox_event` row holding a `reservation.confirmed` event.
4. The commit makes all of it durable at once. Debezium reads the committed row from the binlog and publishes it to Kafka; this app never talks to Kafka or a mail server.

## How the itinerary email evolved

The email is the part of this project that changed most, and each step fixed a problem the last one had.

1. **Sent inside the request.** The original controller built the PDF and sent the email before returning. A slow or failing mail server made booking slow or failed it, and a crash after the commit lost the email.
2. **Polling outbox.** The booking transaction inserted an `itinerary_outbox` row, and a scheduled worker (every 5 s, under a ShedLock lock) built the PDF and sent it, retrying with exponential backoff and marking a row `FAILED` after 6 attempts. Every booking got its email, and a mail outage no longer touched bookings. But the app now owned SMTP settings, retry logic and a worker. Every new kind of message would need another table and worker, and the table was polled whether or not anything was due.
3. **Change data capture into a notification hub (now).** The booking transaction writes a generic `outbox_event` row. Debezium tails the MySQL binlog and publishes the row to the `flight.events` Kafka topic, keyed by reservation id. [notification-hub](https://github.com/ABHI-742/notification-hub) consumes it. The hub validates it against a JSON Schema, fetches the PDF from this app's internal endpoint and sends the email, with retry topics and a dead-letter queue. This app keeps only what is its job: the booking, and an event saying it happened.

The move kept the guarantee from step 2: the event is written in the booking's own transaction, so it commits or rolls back with it, and a repeated submit writes no second event. The old `itinerary_outbox` table is still in the schema, unused. Rows still pending when migration V3 runs are not emailed.

## Access

| Area | Who can use it |
| --- | --- |
| Home, registration, login, CSS | Anyone |
| Flight search and booking | Signed-in users (anonymous visitors are sent to the login page) |
| Check-in REST API (`/reservations/**`) | Users with the `ADMIN` role, over HTTP Basic |
| `/internal/reservations/{id}/itinerary.pdf` | Callers sending `X-Service-Token` equal to `NOTIFY_SERVICE_TOKEN` (compared in constant time); refused for everyone when the token is not set |
| `/livez`, `/readyz` (app port) | Anyone (status only) |
| Actuator: `/actuator/health`, `/actuator/prometheus` | Only on the management port (9081), which Docker Compose keeps on its internal network |

## Design decisions

- **Two ways in, one security config.** Browser pages use a session and form login with CSRF tokens; the check-in API is stateless and authenticates every request with HTTP Basic, so it needs no CSRF token. Both share the same users and roles. The internal endpoint has its own rule: a service token, no session, no CSRF.
- **Roles never come from the client.** Registration binds only the fields it expects, so a form that adds `roles[0]=ADMIN` is ignored. Admins are granted in the database (`role` and `user_role`).
- **No overselling, without holding locks.** Taking a seat is one statement: `UPDATE flight SET seats_booked = seats_booked + 1 WHERE id = ? AND seats_booked < total_seats`. The database locks the row for that statement, so when one seat is left, exactly one booking gets "1 row updated" and the others get 0 and are told the flight is full. There is no read-then-write gap and no lock held while the user fills in the form. A `CHECK` constraint backs this up in the schema. A test fires 10 bookings at a 3-seat flight at once: exactly 3 succeed.
- **A double click books once.** Each booking form carries a one-time token, stored as the reservation's unique `booking_reference`. A repeated submit finds the existing reservation and returns it. If two identical submits race, the unique index rejects the second insert, its transaction rolls back (including its seat), and it shows the first reservation instead.
- **Events cannot be written outside a transaction.** `ReservationEvents` uses `Propagation.MANDATORY`, so calling it without a surrounding transaction fails instead of writing an event that might not match the data. Each event is a versioned JSON envelope (`eventId`, `type`, `version`, `occurredAt`, `source`, `aggregateId`, `requestId`, `data`). A test checks every event this app writes against the hub's JSON Schemas, kept in [`src/test/resources/contracts`](src/test/resources/contracts).
- **Check-in emits once.** Updating a reservation goes through the service, and only the change from not checked in to checked in writes `reservation.checked_in`; later updates to the bag count don't.
- **The outbox table stays small.** Debezium publishes a row moments after it commits, so a ShedLock-guarded task deletes rows older than 7 days (`app.outbox.retention`), which leaves room to re-run the connector from an older position.
- **Measured, not guessed.** Micrometer exports booking outcomes (`flight_bookings_total{outcome=booked|repeat|full}`), events written (`outbox_events_total{type}`, counted after commit) and request latency histograms (p50/p95/p99 per endpoint). Metrics are served only on a separate management port that Compose doesn't publish; if Actuator is ever configured to share the app port, the security rules still require an admin for them.
- **One ID per request.** A filter puts a request ID in the logging context and the `X-Request-Id` response header. A well-formed incoming `X-Request-Id` (letters, digits and dashes, up to 64) is reused. The ID is also written into each event, so the hub's logs for a notification carry the ID of the booking request that caused it.
- **The schema is versioned.** [Flyway](https://flywaydb.org/) creates and changes tables from the SQL files in [`db/migration`](src/main/resources/db/migration). Hibernate only checks the schema matches the entities and never changes it. The tests build their database from the same migrations.
- **Health checks reveal only UP or DOWN.** `/livez` and `/readyz` are served on the app port, so a load balancer can reach them without the management port; readiness checks the database.
- **No card data.** The original form collected card numbers it never used; they were removed instead of stored.
- **Secrets stay out of the repo and the logs.** Database credentials and the service token come from environment variables, and passwords and passenger contact details are not logged.

## Tests

```bash
./mvnw test
```

24 tests, run on every push by GitHub Actions. They use H2, so no MySQL, Kafka or mail server is needed:

- the check-in API refuses anonymous callers (401) and users without `ADMIN` (403), and admins get 404 for an unknown reservation
- booking pages redirect anonymous visitors to the login page
- a wrong password shows a message instead of an error page
- forms without a CSRF token are refused
- registration ignores roles sent by the client, rejects mismatched passwords, and the new user can log in
- a flight takes many reservations, and the booking form carries a one-time token
- submitting the same form twice books one seat
- a full flight refuses the booking
- 10 simultaneous bookings for a 3-seat flight: exactly 3 succeed and 7 are refused
- each booking writes exactly one `reservation.confirmed` event, even when the form is submitted twice
- the first check-in writes one `reservation.checked_in` event, and later updates write none
- every event matches the notification-hub JSON Schemas
- outbox rows older than the retention are deleted
- the itinerary PDF is served only with the right service token
- every response carries a request ID, and a valid incoming one is reused
- bookings and outbox events are counted in the metrics, which need an admin when Actuator shares the app port
- health checks and the `/livez` and `/readyz` probes are public and show only the status, and the schema comes from the Flyway migrations

The whole path (booking → binlog → Kafka → hub → email with the PDF attached) was also run by hand on the notification-hub Compose stack on 2026-12-04; see that repository's README.

### Load test

[`loadtest/booking.js`](loadtest/booking.js) is a [k6](https://k6.io) script for the browser flow. Each virtual user registers once and signs in; then, at a constant arrival rate for 60 seconds, 60% of iterations search for flights and 40% open the booking form and submit it (CSRF token and one-time booking token included). Every booking goes to the same flight, which is the worst case for the seat `UPDATE`.

| Rate | Requests | Failed | Search p50 / p95 / p99 | Booking form p50 / p95 / p99 | Book (`POST`) p50 / p95 / p99 |
| --- | --- | --- | --- | --- | --- |
| 20 iterations/s | 1,757 | 0 | 8.2 / 18.7 / 28.9 ms | 9.2 / 21.2 / 26.5 ms | 24.8 / 50.9 / 64.9 ms |
| 50 iterations/s | 4,288 | 0 | 5.8 / 122 / 273 ms | 6.7 / 109 / 260 ms | 37.5 / 610 / 766 ms |

Measured on 2026-12-04 with the Docker Compose stack (app, MySQL 8, Prometheus, Grafana) and k6 0.54 on the same Compose network, all on one Windows 11 laptop. **This was the polling-outbox version (step 2 above)**, before the email moved to notification-hub. It has not been re-run since. After both runs, `seats_booked` and the reservation count were both 1,718, with one outbox row per reservation. No SMTP server was running, so the worker was retrying every row with backoff during the test.

At 50 iterations/s the medians stay low, but the tail grows tenfold, most for bookings. That is consistent with every booking queueing on the one flight row's lock while the outbox worker retried its backlog, but it wasn't profiled. These numbers are a baseline from one machine, not production capacity.

The load test also found a real bug: flight search used a native query on table `Flight`, but MySQL on Linux treats table names as case-sensitive and Flyway creates `flight`, so search failed in the Docker deployment while the H2 tests passed. The query now uses the real table name.

## Tech stack

Java 17, Spring Boot 3.3, Spring Security 6, Spring Data JPA (Hibernate), MySQL, Flyway, ShedLock, Micrometer and Prometheus, Grafana, Thymeleaf, iText 5, Docker. Events go out through Debezium and Kafka (run by notification-hub). Tests use JUnit 5, MockMvc, an in-memory H2 database and networknt json-schema-validator; load tests use k6.

## Run locally

**With Docker Compose** (MySQL and the app, without notifications):

```bash
cp .env.example .env    # set DB_PASSWORD
docker compose up --build
curl http://localhost:8081/flightreservation/readyz
```

Add `--profile monitoring` to start Prometheus (http://localhost:9090) and Grafana (http://localhost:3000, "Flight Reservation" dashboard, read-only anonymous access). Both listen on localhost only.

**With notifications:** clone [notification-hub](https://github.com/ABHI-742/notification-hub) next to this repository and run its `docker compose up -d --build`. It builds this app and starts MySQL with the binlog settings Debezium needs, plus Kafka, Debezium, the hub and Mailpit, where the itinerary emails arrive.

**Without Docker for the app:** create an empty MySQL database named `reservation`, export the variables from [`.env.example`](.env.example), and run `./mvnw spring-boot:run`. Flyway creates the tables on start-up. A database left over from an older version of this app (tables made by Hibernate's `ddl-auto`) has no Flyway history, so Flyway stops with an error instead of guessing; start from an empty database.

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
- One passenger per booking, and no seat selection or cancellations
- Without notification-hub and Debezium running, events pile up in `outbox_event` (until the 7-day cleanup) and no email is sent
- Emails are at least once end to end; the hub skips events it has already handled, which covers redelivery but not every crash window
- Metrics and logs only; no distributed tracing
- Load figures come from one laptop, and predate the move to the hub
