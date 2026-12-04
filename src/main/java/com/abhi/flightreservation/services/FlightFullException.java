package com.abhi.flightreservation.services;

/** No seats are left on the flight. */
public class FlightFullException extends RuntimeException {

	public FlightFullException(Long flightId) {
		super("Flight " + flightId + " has no seats left");
	}
}
