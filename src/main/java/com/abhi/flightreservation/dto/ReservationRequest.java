package com.abhi.flightreservation.dto;

/**
 * Form data for booking a seat. No payment is taken, so the form collects no card details.
 */
public class ReservationRequest {

	private Long flightId;
	/** One-time token put in the form when it is shown; makes a repeated submit safe. */
	private String bookingToken;
	private String passengerFirstName;
	private String passengerLastName;
	private String passengerEmail;
	private String passengerPhone;

	public Long getFlightId() {
		return flightId;
	}

	public void setFlightId(Long flightId) {
		this.flightId = flightId;
	}

	public String getBookingToken() {
		return bookingToken;
	}

	public void setBookingToken(String bookingToken) {
		this.bookingToken = bookingToken;
	}

	public String getPassengerFirstName() {
		return passengerFirstName;
	}

	public void setPassengerFirstName(String passengerFirstName) {
		this.passengerFirstName = passengerFirstName;
	}

	public String getPassengerLastName() {
		return passengerLastName;
	}

	public void setPassengerLastName(String passengerLastName) {
		this.passengerLastName = passengerLastName;
	}

	public String getPassengerEmail() {
		return passengerEmail;
	}

	public void setPassengerEmail(String passengerEmail) {
		this.passengerEmail = passengerEmail;
	}

	public String getPassengerPhone() {
		return passengerPhone;
	}

	public void setPassengerPhone(String passengerPhone) {
		this.passengerPhone = passengerPhone;
	}

	/** Only the flight is logged; passenger contact details stay out of the logs. */
	@Override
	public String toString() {
		return "ReservationRequest [flightId=" + flightId + "]";
	}
}
