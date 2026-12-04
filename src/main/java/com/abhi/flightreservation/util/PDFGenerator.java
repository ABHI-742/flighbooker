package com.abhi.flightreservation.util;

import java.io.ByteArrayOutputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.abhi.flightreservation.entities.Reservation;
import com.itextpdf.text.Document;
import com.itextpdf.text.DocumentException;
import com.itextpdf.text.Phrase;
import com.itextpdf.text.pdf.PdfPCell;
import com.itextpdf.text.pdf.PdfPTable;
import com.itextpdf.text.pdf.PdfWriter;

@Component
public class PDFGenerator {
	
	
	private static final Logger LOGGER = LoggerFactory.getLogger(PDFGenerator.class);
	
	
	/** The itinerary as PDF bytes, built in memory (nothing is written to disk). */
	public byte[] itinerary(Reservation reservation) {
		LOGGER.debug("Generating the itinerary for reservation {}", reservation.getId());
		Document document = new Document();
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try {
			PdfWriter.getInstance(document, out);
			document.open();
			document.add(generateTable(reservation));
			document.close();
		} catch (DocumentException e) {
			throw new IllegalStateException("Could not generate the itinerary for reservation " + reservation.getId(), e);
		}
		return out.toByteArray();
	}

	private PdfPTable generateTable(Reservation reservation) {
		PdfPTable table = new PdfPTable(2);

		PdfPCell cell;

		cell = new PdfPCell(new Phrase("Flight Itinerary"));
		cell.setColspan(2);
		table.addCell(cell);

		cell = new PdfPCell(new Phrase("Flight Details"));
		cell.setColspan(2);
		table.addCell(cell);

		table.addCell("Airlines ");
		table.addCell(reservation.getFlight().getOperatingAirlines());

		table.addCell("Departure City");
		table.addCell(reservation.getFlight().getDepartureCity());

		table.addCell("Arrival City");
		table.addCell(reservation.getFlight().getArrivalCity());

		table.addCell("Flight Number");
		table.addCell(reservation.getFlight().getFlightNumber());

		table.addCell("Departure Date");
		table.addCell(text(reservation.getFlight().getDateOfDeparture()));

		table.addCell("Departure Time");
		table.addCell(text(reservation.getFlight().getEstimatedDepartureTime()));

		cell = new PdfPCell(new Phrase("Passenger Details"));
		cell.setColspan(2);
		table.addCell(cell);

		table.addCell("First Name");
		table.addCell(reservation.getPassenger().getFirstName());

		table.addCell("Last Name");
		table.addCell(reservation.getPassenger().getLastName());

		table.addCell("Email");
		table.addCell(reservation.getPassenger().getEmail());

		table.addCell("Phone");
		table.addCell(text(reservation.getPassenger().getPhone()));

		return table;
	}

	/** Optional fields (phone, departure time) print as blank cells instead of failing the PDF. */
	private static String text(Object value) {
		return value == null ? "" : value.toString();
	}
}
