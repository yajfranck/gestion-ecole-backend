package com.galactique.gestionecole.audit.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import com.galactique.gestionecole.audit.domain.AuditEventRepository;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:audit_retention_tests;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@ActiveProfiles("local")
class AuditRetentionTests {
	private static final Instant NOW = Instant.parse("2030-06-15T12:00:00Z");

	@Autowired JdbcTemplate jdbc;
	@Autowired AuditEventRepository events;
	@Autowired AuditSettings settings;

	@BeforeEach
	void prepare() {
		jdbc.update("DELETE FROM audit_events");
	}

	@Test
	void theDefaultConfigurationKeepsOneYear() {
		insert("2029-06-15T11:59:59Z");
		insert("2029-06-15T12:00:00Z");
		insert("2030-06-15T11:00:00Z");

		new AuditRetentionService(events, settings, Clock.fixed(NOW, ZoneOffset.UTC)).purgeExpired();

		assertThat(jdbc.queryForList("SELECT occurred_at FROM audit_events ORDER BY occurred_at", Timestamp.class))
			.extracting(Timestamp::toInstant)
			.containsExactly(Instant.parse("2029-06-15T12:00:00Z"), Instant.parse("2030-06-15T11:00:00Z"));
	}

	@ParameterizedTest
	@CsvSource({"P18M, 2028-12-15T12:00:00Z", "P90D, 2030-03-17T12:00:00Z"})
	void theRetentionCanBeConfigured(String retention, Instant expected) {
		context("AUDIT_RETENTION=" + retention, "AUDIT_TIME_ZONE=UTC").run(context -> {
			assertThat(context.getBean(AuditSettings.class).retainedSince(NOW)).isEqualTo(expected);
			assertThat(context.getBean(AuditSettings.class).timeZone().getId()).isEqualTo("UTC");
		});
	}

	@ParameterizedTest
	@ValueSource(strings = {"AUDIT_RETENTION=P0D", "AUDIT_RETENTION=P-1Y", "AUDIT_RETENTION=longtemps", "AUDIT_TIME_ZONE=Mars/Base"})
	void anUnusableSettingPreventsStartup(String property) {
		context(property).run(context -> assertThat(context).hasFailed());
	}

	/** Lit le vrai {@code application.yaml}, donc les noms de variables documentés. */
	private static ApplicationContextRunner context(String... properties) {
		return new ApplicationContextRunner().withInitializer(new ConfigDataApplicationContextInitializer())
			.withInitializer(context -> context.getBeanFactory().setConversionService(new ApplicationConversionService()))
			.withPropertyValues(properties).withBean(AuditSettings.class);
	}

	private void insert(String at) {
		jdbc.update("""
			INSERT INTO audit_events (id, occurred_at, action, http_method, route, http_status, outcome, request_id)
			VALUES (?, ?, 'STUDENT_CREATE', 'POST', '/api/v1/test', 201, 'SUCCESS', 'request')
			""", UUID.randomUUID(), Timestamp.from(Instant.parse(at)));
	}
}
