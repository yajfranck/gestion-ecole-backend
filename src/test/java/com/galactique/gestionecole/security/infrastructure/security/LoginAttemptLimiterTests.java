package com.galactique.gestionecole.security.infrastructure.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.flywaydb.core.Flyway;
import org.h2.jdbcx.JdbcConnectionPool;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class LoginAttemptLimiterTests {
	private Instant now = Instant.parse("2026-12-24T10:00:00Z");
	private final Clock clock = new Clock() {
		@Override public ZoneId getZone() { return ZoneOffset.UTC; }
		@Override public Clock withZone(ZoneId zone) { return this; }
		@Override public Instant instant() { return now; }
	};
	private JdbcConnectionPool dataSource;
	private JdbcTemplate jdbc;
	private LoginAttemptLimiter limiter;

	@BeforeEach
	void migrate() {
		dataSource = JdbcConnectionPool.create("jdbc:h2:mem:login_attempts_" + UUID.randomUUID()
			+ ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
		dataSource.setMaxConnections(20);
		Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").target("32").load().migrate();
		jdbc = new JdbcTemplate(dataSource);
		limiter = newInstance(3);
	}

	@AfterEach
	void close() {
		jdbc.execute("SHUTDOWN");
		dataSource.dispose();
	}

	/** Une nouvelle instance ne partage que la base, comme un second serveur ou un redémarrage. */
	private LoginAttemptLimiter newInstance(int maxFailures) {
		return new LoginAttemptLimiter(jdbc, new JdbcTransactionManager(dataSource), clock, maxFailures, Duration.ofMinutes(15));
	}

	@Test
	void blocksOnlyTheTargetedLoginUntilTheWindowEnds() {
		limiter.recordFailure("User@example.org");
		limiter.recordFailure(" user@example.org ");
		assertTrue(limiter.blockedFor("user@example.org").isEmpty());
		now = now.plusSeconds(300);
		limiter.recordFailure("USER@example.org");
		assertEquals(Optional.of(Duration.ofMinutes(10)), limiter.blockedFor("user@example.org"));
		assertTrue(limiter.blockedFor("other@example.org").isEmpty());
		now = now.plusSeconds(600);
		assertTrue(limiter.blockedFor("user@example.org").isEmpty());
		limiter.recordFailure("user@example.org");
		assertTrue(limiter.blockedFor("user@example.org").isEmpty());
	}

	@Test
	void aSuccessfulLoginClearsPreviousFailures() {
		limiter.recordFailure("user@example.org");
		limiter.recordFailure("user@example.org");
		limiter.reset("user@example.org");
		limiter.recordFailure("user@example.org");
		assertTrue(limiter.blockedFor("user@example.org").isEmpty());
	}

	@Test
	void countersAreSharedBetweenInstancesAndSurviveARestart() {
		limiter.recordFailure("user@example.org");
		newInstance(3).recordFailure("user@example.org");
		limiter.recordFailure("user@example.org");
		assertEquals(Optional.of(Duration.ofMinutes(15)), newInstance(3).blockedFor("user@example.org"));
	}

	@Test
	void theTypedLoginIsNeverStored() {
		limiter.recordFailure("user@example.org");
		String hash = jdbc.queryForObject("SELECT login_hash FROM login_attempts", String.class);
		assertTrue(hash.matches("[0-9a-f]{64}"));
		assertFalse(jdbc.queryForList("SELECT * FROM login_attempts").toString().contains("example"));
	}

	@Test
	void aFailureStaysCountedWhenTheSurroundingTransactionRollsBack() {
		new TransactionTemplate(new JdbcTransactionManager(dataSource)).executeWithoutResult(status -> {
			limiter.recordFailure("user@example.org");
			status.setRollbackOnly();
		});
		assertEquals(1, jdbc.queryForObject("SELECT failure_count FROM login_attempts", Integer.class));
	}

	@Test
	void simultaneousFailuresAreAllCounted() throws Exception {
		int threads = 12;
		var instances = List.of(newInstance(threads), newInstance(threads));
		var start = new CountDownLatch(1);
		try (var executor = Executors.newFixedThreadPool(threads)) {
			List<Future<?>> results = new ArrayList<>();
			for (int index = 0; index < threads; index++) {
				var instance = instances.get(index % 2);
				results.add(executor.submit(() -> {
					start.await();
					instance.recordFailure("user@example.org");
					return null;
				}));
			}
			start.countDown();
			for (var result : results) { result.get(); }
		}
		assertEquals(threads, jdbc.queryForObject("SELECT failure_count FROM login_attempts", Integer.class));
		assertTrue(instances.getFirst().blockedFor("user@example.org").isPresent());
	}

	@Test
	void expiredCountersArePurged() {
		limiter.recordFailure("old@example.org");
		now = now.plusSeconds(600);
		limiter.recordFailure("recent@example.org");
		now = now.plusSeconds(300);
		limiter.purgeExpired();
		assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM login_attempts", Integer.class));
	}
}
