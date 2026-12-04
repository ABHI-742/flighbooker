# Flight Reservation

A Spring Boot web app for searching flights, booking a seat and emailing the passenger a PDF itinerary, plus a small REST API that check-in staff use to look up reservations and record bags and check-in.

## Features

- Register and log in (passwords hashed with BCrypt)
- Search flights by origin, destination and date
- Book a seat for a passenger; an itinerary PDF is generated with iText and emailed
- Check-in REST API: `GET /reservations/{id}` and `POST /reservations` (bags, checked-in flag)

No payment is taken: this is a demo booking system, so the booking form collects no card details.

## Security

| Area | Who can use it |
| --- | --- |
| Home, registration, login, CSS | Anyone |
| Flight search and booking | Signed-in users (anonymous visitors are sent to the login page) |
| Check-in REST API (`/reservations/**`) | Users with the `ADMIN` role, over HTTP Basic |

- Roles are never taken from the registration form, so nobody can sign themselves up as an admin. Give a user the `ADMIN` role by adding a row to `role` and `user_role` in the database.
- Browser forms are protected against CSRF; the stateless check-in API authenticates every request instead.
- Passwords, card data and passenger contact details are kept out of the logs.
- Database and mail credentials come from environment variables; nothing secret is committed.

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

## Limitations

- No admin screens: flights and roles are managed in the database
- Flight search matches city codes exactly
- The itinerary is emailed synchronously while the booking request waits
