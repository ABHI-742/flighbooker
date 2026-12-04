package com.abhi.flightreservation.services;

import java.nio.file.Paths;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.abhi.flightreservation.entities.ItineraryOutbox;
import com.abhi.flightreservation.entities.Reservation;
import com.abhi.flightreservation.repos.ItineraryOutboxRepository;
import com.abhi.flightreservation.repos.ReservationRepository;
import com.abhi.flightreservation.util.EmailUtil;
import com.abhi.flightreservation.util.PDFGenerator;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

/**
 * Sends the itinerary emails that bookings left in the outbox.
 *
 * <p>Each due row is handled on its own: the PDF is generated and the email sent with no database
 * transaction open, then the row is marked SENT. A failure schedules a retry with exponential backoff
 * (30 s, 1 min, 2 min, ... capped at 1 h) and the row is marked FAILED after the last attempt. Delivery
 * is at least once: if the app stops between sending and marking the row, the email is sent again.
 */
@Component
public class ItineraryOutboxWorker {

	private static final Logger LOGGER = LoggerFactory.getLogger(ItineraryOutboxWorker.class);
	private static final Duration FIRST_RETRY = Duration.ofSeconds(30);
	private static final Duration MAX_RETRY = Duration.ofHours(1);

	private final ItineraryOutboxRepository outbox;
	private final ReservationRepository reservations;
	private final PDFGenerator pdfGenerator;
	private final EmailUtil emailUtil;
	private final String itineraryDir;
	private final int maxAttempts;
	private final Clock clock = Clock.systemUTC();
	private final MeterRegistry meterRegistry;

	public ItineraryOutboxWorker(ItineraryOutboxRepository outbox, ReservationRepository reservations,
			PDFGenerator pdfGenerator, EmailUtil emailUtil,
			@Value("${com.abhi.flightreservation.itinerary.dirpath}") String itineraryDir,
			@Value("${app.itinerary.max-attempts:6}") int maxAttempts, MeterRegistry meterRegistry) {
		this.outbox = outbox;
		this.reservations = reservations;
		this.pdfGenerator = pdfGenerator;
		this.emailUtil = emailUtil;
		this.itineraryDir = itineraryDir;
		this.maxAttempts = maxAttempts;
		this.meterRegistry = meterRegistry;
		Gauge.builder("itinerary.outbox.pending", outbox, repo -> repo.countByStatus(ItineraryOutbox.PENDING))
			.description("Itinerary emails waiting to be sent or retried")
			.register(meterRegistry);
	}

	@Scheduled(fixedDelayString = "${app.itinerary.poll-interval-ms:5000}",
			initialDelayString = "${app.itinerary.initial-delay-ms:10000}")
	@SchedulerLock(name = "itineraryOutbox", lockAtMostFor = "PT5M")
	public void poll() {
		dispatchDue();
	}

	/** Sends every row that is due now. Returns how many were sent. */
	public int dispatchDue() {
		List<ItineraryOutbox> due = outbox
			.findTop20ByStatusAndNextAttemptAtLessThanEqualOrderByIdAsc(ItineraryOutbox.PENDING, now());
		int sent = 0;
		for (ItineraryOutbox row : due) {
			if (dispatch(row)) {
				sent++;
			}
		}
		return sent;
	}

	private boolean dispatch(ItineraryOutbox row) {
		try {
			Reservation reservation = reservations.findById(row.getReservationId())
				.orElseThrow(() -> new IllegalStateException("Reservation " + row.getReservationId() + " not found"));
			String filePath = Paths.get(itineraryDir, reservation.getId() + ".pdf").toString();
			pdfGenerator.generateItinerary(reservation, filePath);
			emailUtil.sendItinerary(reservation.getPassenger().getEmail(), filePath);
		} catch (RuntimeException e) {
			recordFailure(row, e);
			return false;
		}
		row.setStatus(ItineraryOutbox.SENT);
		row.setAttempts(row.getAttempts() + 1);
		row.setSentAt(now());
		row.setLastError(null);
		outbox.save(row);
		LOGGER.info("Itinerary sent for reservation {}", row.getReservationId());
		count("sent");
		return true;
	}

	private void recordFailure(ItineraryOutbox row, RuntimeException e) {
		int attempts = row.getAttempts() + 1;
		row.setAttempts(attempts);
		row.setLastError(truncate(e.getClass().getSimpleName() + ": " + e.getMessage()));
		if (attempts >= maxAttempts) {
			row.setStatus(ItineraryOutbox.FAILED);
			count("failed");
			LOGGER.error("Giving up on the itinerary for reservation {} after {} attempts", row.getReservationId(), attempts, e);
		} else {
			row.setNextAttemptAt(now().plus(backoff(attempts)));
			count("retry");
			LOGGER.warn("Itinerary for reservation {} failed (attempt {}), retrying at {}", row.getReservationId(),
					attempts, row.getNextAttemptAt());
		}
		outbox.save(row);
	}

	static Duration backoff(int attempts) {
		Duration delay = FIRST_RETRY.multipliedBy(1L << Math.min(attempts - 1, 20));
		return delay.compareTo(MAX_RETRY) > 0 ? MAX_RETRY : delay;
	}

	private void count(String outcome) {
		meterRegistry.counter("itinerary.emails", "outcome", outcome).increment();
	}

	private LocalDateTime now() {
		return LocalDateTime.now(clock);
	}

	private static String truncate(String message) {
		return message.length() <= 500 ? message : message.substring(0, 500);
	}
}
