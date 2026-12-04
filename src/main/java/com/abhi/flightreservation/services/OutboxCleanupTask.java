package com.abhi.flightreservation.services;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.abhi.flightreservation.repos.OutboxEventRepository;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

/**
 * Deletes old outbox rows. Debezium publishes each row from the binlog moments after it commits, so
 * the table is only a short-term record; the retention (7 days by default) leaves room to re-run the
 * connector from an older position if needed. ShedLock lets one instance at a time run it.
 */
@Component
public class OutboxCleanupTask {

	private static final Logger LOGGER = LoggerFactory.getLogger(OutboxCleanupTask.class);

	private final OutboxEventRepository outbox;
	private final Duration retention;

	public OutboxCleanupTask(OutboxEventRepository outbox, @Value("${app.outbox.retention:7d}") Duration retention) {
		this.outbox = outbox;
		this.retention = retention;
	}

	@Scheduled(fixedDelayString = "${app.outbox.cleanup-interval-ms:3600000}",
			initialDelayString = "${app.outbox.cleanup-initial-delay-ms:60000}")
	@SchedulerLock(name = "outboxCleanup", lockAtMostFor = "PT10M")
	@Transactional
	public void deleteOldEvents() { // void: ShedLock's proxy cannot lock a method returning a primitive
		int deleted = outbox.deleteCreatedBefore(LocalDateTime.now(ZoneOffset.UTC).minus(retention));
		if (deleted > 0) {
			LOGGER.info("Deleted {} outbox events older than {}", deleted, retention);
		}
	}
}
