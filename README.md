# Flight Reservation

A Spring Boot web app for searching flights, booking a seat and emailing the passenger a PDF itinerary, plus a small REST API that check-in staff use to look up reservations and record bags and check-in.

## Features

- Register and log in (passwords hashed with BCrypt)
- Search flights by origin, destination and date
- Book a seat for a passenger; an itinerary PDF is generated with iText and emailed
- Check-in REST API: `GET /reservations/{id}` and `POST /reservations` (bags, checked-in flag)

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
        SVC[ReservationService]
        PDF[iText itinerary]
        MAIL[JavaMail]
    end
    SEC --> MVC --> SVC
    SEC --> REST --> DB
    SVC --> DB[(MySQL<br/>users, roles, flights,<br/>passengers, reservations)]
    SVC --> PDF --> MAIL --> SMTP[(SMTP server)]
```

Booking runs in one transaction: the passenger and reservation rows are saved, then the itinerary PDF is written and emailed.

## Access

| Area | Who can use it |
| --- | --- |
| Home, registration, login, CSS | Anyone |
| Flight search and booking | Signed-in users (anonymous visitors are sent to the login page) |
| Check-in REST API (`/reservations/**`) | Users with the `ADMIN` role, over HTTP Basic |

## Design decisions

- **Two ways in, one security config.** Browser pages use a session and form login with CSRF tokens; the check-in API is stateless and authenticates every request with HTTP Basic, so it needs no CSRF token. Both share the same users and roles.
- **Roles never come from the client.** Registration binds only the fields it expects, so a form that adds `roles[0]=ADMIN` is ignored. Admins are granted in the database (`role` and `user_role`).
- **The email is not part of the booking's success.** If the mail server is down, the booking is still saved and the user still sees the confirmation; the failure is logged.
- **No card data.** The original form collected card numbers it never used; they were removed instead of stored.
- **Secrets stay out of the repo and the logs.** Database and mail credentials come from environment variables, and passwords and passenger contact details are not logged.

## Tests

```bash
./mvnw test
```

10 tests, run on every push by GitHub Actions. They use H2, so no MySQL or mail server is needed:

- the check-in API refuses anonymous callers (401) and users without `ADMIN` (403), and admins get 404 for an unknown reservation
- booking pages redirect anonymous visitors to the login page
- a wrong password shows a message instead of an error page
- forms without a CSRF token are refused
- registration ignores roles sent by the client, rejects mismatched passwords, and the new user can log in
- a signed-in user can book even when the itinerary email fails

## Tech stack

Java 17, Spring Boot 3.3, Spring Security 6, Spring Data JPA (Hibernate), MySQL, Thymeleaf, iText 5, JavaMail. Tests use JUnit 5, MockMvc and an in-memory H2 database.

## Run locally

1. Create a MySQL database named `reservation`. Tables are created on start-up (`DDL_AUTO=update` by default).
2. Set the environment variables listed in [`.env.example`](.env.example). `DB_PASSWORD` is required. `MAIL_USERNAME` and `MAIL_PASSWORD` are optional; without them bookings still work and the email step logs an error. For Gmail, use an app password.
3. Start the app:

   ```bash
   ./mvnw spring-boot:run
   ```

4. Open http://localhost:8081/flightreservation/ and insert a few rows into the `flight` table to search for.

Calling the check-in API as an admin:

```bash
curl -u agent@example.com:password http://localhost:8081/flightreservation/reservations/1
```

## Limitations

- No admin screens: flights and roles are managed in the database
- Flight search matches city codes exactly
- The itinerary is emailed synchronously while the booking request waits
- Seats are not counted, so a flight can be overbooked
