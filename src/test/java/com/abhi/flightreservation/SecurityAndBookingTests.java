package com.abhi.flightreservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.sql.Date;
import java.sql.Timestamp;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import com.abhi.flightreservation.entities.Flight;
import com.abhi.flightreservation.entities.OutboxEvent;
import com.abhi.flightreservation.repos.OutboxEventRepository;
import com.abhi.flightreservation.services.OutboxCleanupTask;
import com.abhi.flightreservation.entities.Role;
import com.abhi.flightreservation.entities.User;
import com.abhi.flightreservation.repos.FlightRepository;
import com.abhi.flightreservation.repos.PassengerRepository;
import com.abhi.flightreservation.repos.ReservationRepository;
import com.abhi.flightreservation.repos.RoleRepository;
import com.abhi.flightreservation.repos.UserRepository;

@SpringBootTest
@AutoConfigureMockMvc
// Spring Boot turns metrics export off in tests by default; this turns it back on.
@org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability
class SecurityAndBookingTests {

	private static final String PASSWORD = "correct-horse";

	@Autowired MockMvc mvc;
	@Autowired UserRepository users;
	@Autowired RoleRepository roles;
	@Autowired FlightRepository flights;
	@Autowired ReservationRepository reservations;
	@Autowired PassengerRepository passengers;
	@Autowired BCryptPasswordEncoder encoder;
	@Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
	@Autowired com.abhi.flightreservation.services.ReservationService reservationService;
	@Autowired org.flywaydb.core.Flyway flyway;
	@Autowired OutboxEventRepository outbox;
	@Autowired OutboxCleanupTask outboxCleanup;
	@Autowired com.fasterxml.jackson.databind.ObjectMapper mapper;

	private Flight flight;

	@BeforeEach
	void setUp() {
		outbox.deleteAll();
		reservations.deleteAll();
		passengers.deleteAll();
		users.deleteAll();
		roles.deleteAll();
		flights.deleteAll();
		Role admin = new Role();
		admin.setName("ADMIN");
		roles.save(admin);
		createUser("agent@example.com", Set.of(admin));
		createUser("traveller@example.com", Set.of());
		flight = new Flight();
		flight.setFlightNumber("AA1");
		flight.setOperatingAirlines("American Airlines");
		flight.setDepartureCity("AUS");
		flight.setArrivalCity("NYC");
		flight.setDateOfDeparture(Date.valueOf("2026-02-05"));
		flight.setEstimatedDepartureTime(Timestamp.valueOf("2026-02-05 03:14:07"));
		flight.setTotalSeats(100);
		flight = flights.save(flight);
	}

	private org.springframework.test.web.servlet.ResultActions book(MockHttpSession session, String token)
			throws Exception {
		return mvc.perform(post("/completeReservation").session(session).with(csrf())
				.param("flightId", flight.getId().toString())
				.param("bookingToken", token)
				.param("passengerFirstName", "Ada")
				.param("passengerLastName", "Lovelace")
				.param("passengerEmail", "ada@example.com"));
	}

	private int seatsBooked() {
		return jdbc.queryForObject("select seats_booked from flight where id = ?", Integer.class, flight.getId());
	}

	private void createUser(String email, Set<Role> userRoles) {
		User user = new User();
		user.setEmail(email);
		user.setPassword(encoder.encode(PASSWORD));
		user.setRoles(new java.util.HashSet<>(userRoles));
		users.save(user);
	}

	private MockHttpSession login(String email) throws Exception {
		MockHttpSession session = new MockHttpSession();
		mvc.perform(post("/login").session(session).with(csrf()).param("email", email).param("password", PASSWORD))
			.andExpect(view().name("findFlights"));
		return session;
	}

	@Test
	void checkInApiRejectsAnonymousCallers() throws Exception {
		mvc.perform(get("/reservations/1")).andExpect(status().isUnauthorized());
	}

	@Test
	void checkInApiRejectsUsersWithoutTheAdminRole() throws Exception {
		mvc.perform(get("/reservations/1").with(httpBasic("traveller@example.com", PASSWORD)))
			.andExpect(status().isForbidden());
	}

	@Test
	void checkInApiAllowsAdminsAndReturns404ForUnknownReservations() throws Exception {
		mvc.perform(get("/reservations/999").with(httpBasic("agent@example.com", PASSWORD)))
			.andExpect(status().isNotFound());
	}

	@Test
	void bookingPagesRedirectAnonymousVisitorsToLogin() throws Exception {
		mvc.perform(get("/showCompleteReservation").param("flightId", flight.getId().toString()))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("**/showLogin"));
	}

	@Test
	void wrongPasswordShowsAMessageInsteadOfAnError() throws Exception {
		mvc.perform(post("/login").with(csrf()).param("email", "traveller@example.com").param("password", "nope"))
			.andExpect(status().isOk())
			.andExpect(view().name("login/login"))
			.andExpect(model().attributeExists("msg"));
	}

	@Test
	void formsWithoutACsrfTokenAreRejected() throws Exception {
		mvc.perform(post("/login").param("email", "traveller@example.com").param("password", PASSWORD))
			.andExpect(status().isForbidden());
	}

	@Test
	void registrationIgnoresRolesSentByTheClientAndTheNewUserCanLogIn() throws Exception {
		Long adminRoleId = roles.findAll().get(0).getId();
		mvc.perform(post("/registerUser").with(csrf())
				.param("email", "new@example.com")
				.param("password", PASSWORD)
				.param("confirmPassword", PASSWORD)
				.param("roles[0].id", adminRoleId.toString()))
			.andExpect(view().name("login/login"));

		User saved = users.findByEmail("new@example.com");
		assertThat(jdbc.queryForObject("select count(*) from user_role where user_id = ?", Integer.class, saved.getId()))
			.isZero();
		assertThat(saved.getPassword()).isNotEqualTo(PASSWORD);

		MockHttpSession session = login("new@example.com");
		mvc.perform(get("/reservations/1").session(session)).andExpect(status().isForbidden());
	}

	@Test
	void registrationRejectsMismatchedPasswords() throws Exception {
		mvc.perform(post("/registerUser").with(csrf())
				.param("email", "other@example.com")
				.param("password", PASSWORD)
				.param("confirmPassword", "something-else"))
			.andExpect(view().name("login/registerUser"));
		assertThat(users.findByEmail("other@example.com")).isNull();
	}

	@Test
	void signedInUserCanBook() throws Exception {
		MockHttpSession session = login("traveller@example.com");
		mvc.perform(post("/completeReservation").session(session).with(csrf())
				.param("flightId", flight.getId().toString())
				.param("passengerFirstName", "Ada")
				.param("passengerLastName", "Lovelace")
				.param("passengerEmail", "ada@example.com"))
			.andExpect(status().isOk())
			.andExpect(view().name("reservationConfirmation"));
		assertThat(reservations.count()).isEqualTo(1);
	}

	@Test
	void theBookingFormCarriesAOneTimeToken() throws Exception {
		MockHttpSession session = login("traveller@example.com");
		mvc.perform(get("/showCompleteReservation").session(session).param("flightId", flight.getId().toString()))
			.andExpect(status().isOk())
			.andExpect(model().attributeExists("bookingToken"))
			.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
				.string(org.hamcrest.Matchers.containsString("name=\"bookingToken\"")));
	}

	@Test
	void aFlightCanHaveManyReservations() throws Exception {
		MockHttpSession session = login("traveller@example.com");
		book(session, "token-1").andExpect(model().attributeExists("reference"));
		book(session, "token-2").andExpect(model().attributeExists("reference"));
		assertThat(reservations.countByFlightId(flight.getId())).isEqualTo(2);
		assertThat(seatsBooked()).isEqualTo(2);
	}

	@Test
	void submittingTheSameFormTwiceBooksOneSeat() throws Exception {
		MockHttpSession session = login("traveller@example.com");
		book(session, "same-token").andExpect(view().name("reservationConfirmation"));
		book(session, "same-token").andExpect(view().name("reservationConfirmation"));
		assertThat(reservations.count()).isEqualTo(1);
		assertThat(seatsBooked()).isEqualTo(1);
	}

	@Test
	void aFullFlightRefusesTheBooking() throws Exception {
		jdbc.update("update flight set total_seats = 1, seats_booked = 1 where id = ?", flight.getId());
		MockHttpSession session = login("traveller@example.com");
		book(session, "late-token")
			.andExpect(view().name("reservationConfirmation"))
			.andExpect(model().attribute("msg", org.hamcrest.Matchers.containsString("full")))
			.andExpect(model().attributeDoesNotExist("reference"));
		assertThat(reservations.count()).isZero();
		assertThat(seatsBooked()).isEqualTo(1);
	}

	@Test
	void concurrentBookingsNeverSellMoreSeatsThanTheFlightHas() throws Exception {
		jdbc.update("update flight set total_seats = 3 where id = ?", flight.getId());
		int attempts = 10;
		java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(attempts);
		java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
		java.util.concurrent.atomic.AtomicInteger booked = new java.util.concurrent.atomic.AtomicInteger();
		java.util.concurrent.atomic.AtomicInteger refused = new java.util.concurrent.atomic.AtomicInteger();
		java.util.List<java.util.concurrent.Future<?>> results = new java.util.ArrayList<>();
		for (int i = 0; i < attempts; i++) {
			String token = "parallel-" + i;
			results.add(pool.submit(() -> {
				start.await();
				com.abhi.flightreservation.dto.ReservationRequest request = new com.abhi.flightreservation.dto.ReservationRequest();
				request.setFlightId(flight.getId());
				request.setBookingToken(token);
				request.setPassengerFirstName("P");
				request.setPassengerLastName(token);
				request.setPassengerEmail(token + "@example.com");
				try {
					reservationService.bookFlight(request);
					booked.incrementAndGet();
				} catch (com.abhi.flightreservation.services.FlightFullException e) {
					refused.incrementAndGet();
				}
				return null;
			}));
		}
		start.countDown();
		for (java.util.concurrent.Future<?> result : results) {
			result.get(30, java.util.concurrent.TimeUnit.SECONDS);
		}
		pool.shutdown();

		assertThat(booked.get()).isEqualTo(3);
		assertThat(refused.get()).isEqualTo(7);
		assertThat(reservations.countByFlightId(flight.getId())).isEqualTo(3);
		assertThat(seatsBooked()).isEqualTo(3);
	}

	@Test
	void healthChecksArePublicAndRevealOnlyTheStatus() throws Exception {
		mvc.perform(get("/actuator/health"))
			.andExpect(status().isOk())
			.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.status").value("UP"))
			.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.components").doesNotExist());
		mvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk());
		// The same probes on the app port, for load balancers that can't reach the management port.
		mvc.perform(get("/livez")).andExpect(status().isOk());
		mvc.perform(get("/readyz")).andExpect(status().isOk());
	}

	@Test
	void schemaIsBuiltByTheFlywayMigrations() {
		assertThat(flyway.info().applied()).hasSize(3);
	}

	// ---- Transactional outbox for notification-hub ----

	@Test
	void eachBookingWritesExactlyOneConfirmationEvent() throws Exception {
		MockHttpSession session = login("traveller@example.com");
		mvc.perform(post("/completeReservation").session(session).with(csrf()).header("X-Request-Id", "book-req-1")
				.param("flightId", flight.getId().toString())
				.param("bookingToken", "queued-token")
				.param("passengerFirstName", "Ada")
				.param("passengerLastName", "Lovelace")
				.param("passengerEmail", "ada@example.com"));
		book(session, "queued-token");
		jdbc.update("update flight set total_seats = seats_booked where id = ?", flight.getId());
		book(session, "refused-token");

		// One event: the repeated submit returns the first booking and the refused one rolls back.
		Long reservationId = reservations.findAll().get(0).getId();
		assertThat(outbox.findAll()).singleElement().satisfies(event -> {
			assertThat(event.getEventType()).isEqualTo("reservation.confirmed");
			assertThat(event.getAggregateType()).isEqualTo("reservation");
			assertThat(event.getMessageKey()).isEqualTo(reservationId.toString());
			assertThat(event.getRequestId()).isEqualTo("book-req-1");
			com.fasterxml.jackson.databind.JsonNode payload = mapper.readTree(event.getPayload());
			assertThat(payload.get("eventId").asText()).isEqualTo(event.getId());
			assertThat(payload.at("/data/passengerEmail").asText()).isEqualTo("ada@example.com");
			assertThat(payload.at("/data/departureDate").asText()).isEqualTo("2026-02-05");
			assertThat(payload.at("/data/bookingReference").asText()).isEqualTo("queued-token");
		});
	}

	@Test
	void theFirstCheckInWritesACheckedInEvent() throws Exception {
		book(login("traveller@example.com"), "checkin-token");
		Long id = reservations.findAll().get(0).getId();
		String body = "{\"id\":" + id + ",\"checkedIn\":true,\"numberOfBags\":2}";

		for (int i = 0; i < 2; i++) {
			mvc.perform(post("/reservations").with(httpBasic("agent@example.com", PASSWORD))
					.contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isOk());
		}

		assertThat(outbox.findByEventType("reservation.checked_in")).singleElement()
			.satisfies(event -> assertThat(mapper.readTree(event.getPayload()).at("/data/numberOfBags").asInt()).isEqualTo(2));
		assertThat(reservations.findById(id).orElseThrow().getCheckedIn()).isTrue();
	}

	@Test
	void outboxPayloadsMatchTheNotificationHubContract() throws Exception {
		book(login("traveller@example.com"), "contract-token");
		Long id = reservations.findAll().get(0).getId();
		mvc.perform(post("/reservations").with(httpBasic("agent@example.com", PASSWORD))
				.contentType(org.springframework.http.MediaType.APPLICATION_JSON)
				.content("{\"id\":" + id + ",\"checkedIn\":true,\"numberOfBags\":1}"))
			.andExpect(status().isOk());

		com.networknt.schema.JsonSchemaFactory factory = com.networknt.schema.JsonSchemaFactory
			.getInstance(com.networknt.schema.SpecVersion.VersionFlag.V202012);
		com.networknt.schema.SchemaValidatorsConfig config = com.networknt.schema.SchemaValidatorsConfig.builder()
			.formatAssertionsEnabled(true).build();
		com.networknt.schema.JsonSchema envelope = factory.getSchema(
				getClass().getResourceAsStream("/contracts/envelope.schema.json"), config);
		java.util.List<OutboxEvent> events = outbox.findAll();
		assertThat(events).extracting(OutboxEvent::getEventType)
			.containsExactlyInAnyOrder("reservation.confirmed", "reservation.checked_in");
		for (OutboxEvent event : events) {
			com.fasterxml.jackson.databind.JsonNode payload = mapper.readTree(event.getPayload());
			assertThat(envelope.validate(payload)).as(event.getEventType() + " envelope").isEmpty();
			com.networknt.schema.JsonSchema data = factory.getSchema(
					getClass().getResourceAsStream("/contracts/" + event.getEventType() + ".v1.json"), config);
			assertThat(data.validate(payload.get("data"))).as(event.getEventType() + " data").isEmpty();
		}
	}

	@Test
	void oldOutboxRowsAreCleanedUp() throws Exception {
		MockHttpSession session = login("traveller@example.com");
		book(session, "old-token");
		book(session, "new-token");
		jdbc.update("update outbox_event set created_at = ? where id = ?",
				Timestamp.valueOf(java.time.LocalDateTime.now().minusDays(8)), outbox.findAll().get(0).getId());
		outboxCleanup.deleteOldEvents();
		assertThat(outbox.count()).isEqualTo(1);
	}

	@Test
	void theItineraryPdfIsOnlyForCallersWithTheServiceToken() throws Exception {
		book(login("traveller@example.com"), "pdf-token");
		Long id = reservations.findAll().get(0).getId();
		String url = "/internal/reservations/" + id + "/itinerary.pdf";

		mvc.perform(get(url)).andExpect(status().isUnauthorized());
		mvc.perform(get(url).header("X-Service-Token", "wrong")).andExpect(status().isUnauthorized());
		// Signing in as a user, even an admin, is not enough.
		mvc.perform(get(url).with(httpBasic("agent@example.com", PASSWORD))).andExpect(status().isForbidden());
		mvc.perform(get("/internal/reservations/999/itinerary.pdf").header("X-Service-Token", "test-service-token"))
			.andExpect(status().isNotFound());
		byte[] pdf = mvc.perform(get(url).header("X-Service-Token", "test-service-token"))
			.andExpect(status().isOk())
			.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
				.contentType(org.springframework.http.MediaType.APPLICATION_PDF))
			.andReturn().getResponse().getContentAsByteArray();
		assertThat(new String(pdf, 0, 5, java.nio.charset.StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
	}

	@Test
	void everyResponseCarriesARequestId() throws Exception {
		mvc.perform(get("/showLogin").header("X-Request-Id", "lb-1234"))
			.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("X-Request-Id", "lb-1234"));
		// An unsafe ID (it could forge log lines) is replaced with a fresh one.
		mvc.perform(get("/showLogin").header("X-Request-Id", "bad\nid"))
			.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
				.string("X-Request-Id", org.hamcrest.Matchers.matchesPattern("[0-9a-f-]{36}")));
	}

	@Test
	void metricsCountBookingsAndAreNotPublicOnTheAppPort() throws Exception {
		MockHttpSession session = login("traveller@example.com");
		book(session, "metric-token");
		book(session, "metric-token");

		mvc.perform(get("/actuator/prometheus")).andExpect(status().is3xxRedirection());
		mvc.perform(get("/actuator/prometheus").with(httpBasic("agent@example.com", PASSWORD)))
			.andExpect(status().isOk())
			.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
				.string(org.hamcrest.Matchers.allOf(
						org.hamcrest.Matchers.containsString("flight_bookings_total{application=\"flightreservation\",outcome=\"booked\"}"),
						org.hamcrest.Matchers.containsString("flight_bookings_total{application=\"flightreservation\",outcome=\"repeat\"}"),
						org.hamcrest.Matchers.containsString("outbox_events_total{application=\"flightreservation\",type=\"reservation.confirmed\"}"),
						org.hamcrest.Matchers.containsString("http_server_requests_seconds_bucket"))));
	}
}
