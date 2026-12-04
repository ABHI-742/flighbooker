package com.abhi.flightreservation.services;

import java.nio.file.Paths;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import com.abhi.flightreservation.entities.Reservation;
import com.abhi.flightreservation.util.EmailUtil;
import com.abhi.flightreservation.util.PDFGenerator;

/**
 * Generates and emails the itinerary on Spring's task executor, off the request thread.
 *
 * <p>This is best effort: if the app stops before the email is sent, it is not retried. A durable
 * version would write an outbox row in the booking transaction and have a worker send it.
 */
@Component
public class ItineraryNotifier {

	private static final Logger LOGGER = LoggerFactory.getLogger(ItineraryNotifier.class);

	@Value("${com.abhi.flightreservation.itinerary.dirpath}")
	private String itineraryDir;

	@Autowired
	private PDFGenerator pdfGenerator;

	@Autowired
	private EmailUtil emailUtil;

	@Async
	public void sendItinerary(Reservation reservation) {
		try {
			String filePath = Paths.get(itineraryDir, reservation.getId() + ".pdf").toString();
			pdfGenerator.generateItinerary(reservation, filePath);
			emailUtil.sendItinerary(reservation.getPassenger().getEmail(), filePath);
			LOGGER.info("Itinerary sent for reservation {}", reservation.getId());
		} catch (RuntimeException e) {
			LOGGER.error("Could not send the itinerary for reservation {}", reservation.getId(), e);
		}
	}
}
