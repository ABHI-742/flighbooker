package com.abhi.flightreservation;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;

// @EnableAsync runs the itinerary email on Spring Boot's task executor instead of the request thread.
@SpringBootApplication
@EnableAsync
public class FlightreservationApplication {
    public static void main(String[] args) {
        SpringApplication.run(FlightreservationApplication.class, args);
    }
}
