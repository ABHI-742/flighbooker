package com.abhi.flightreservation.repos;

import java.util.Date;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.abhi.flightreservation.entities.Flight;

public interface FlightRepository extends JpaRepository<Flight, Long> {

	// Lower-case table name: MySQL on Linux treats table names as case-sensitive, and Flyway creates "flight".
	@Query(value="select * from flight where arrival_city=:arrivalCity and departure_city=:departureCity and date_of_departure=:dateOfDepature",nativeQuery=true)
	List<Flight> findFlights(@Param("departureCity")String from, @Param("arrivalCity")String to, @Param("dateOfDepature")Date departureDate);

	/**
	 * Takes one seat if any are left. The check and the increment are one UPDATE, so the database
	 * row lock serialises concurrent bookings: when one seat is left, exactly one caller gets 1 back
	 * and the others get 0. No read-then-write race, and no lock held across the request.
	 *
	 * @return 1 if a seat was taken, 0 if the flight is full (or does not exist)
	 */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update Flight f set f.seatsBooked = f.seatsBooked + 1 where f.id = :id and f.seatsBooked < f.totalSeats")
	int reserveSeat(@Param("id") Long id);
}
