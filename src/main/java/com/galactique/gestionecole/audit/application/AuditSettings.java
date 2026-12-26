package com.galactique.gestionecole.audit.application;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Réglages {@code app.audit} : durée de conservation et fuseau des dates du journal. */
@Component
public class AuditSettings {
	private final Period retention;
	private final ZoneId timeZone;

	public AuditSettings(@Value("${app.audit.retention:P1Y}") Period retention,
		@Value("${app.audit.time-zone:Africa/Douala}") ZoneId timeZone) {
		// Une durée nulle ou négative viderait tout le journal : le démarrage est refusé.
		if (retention.isZero() || retention.isNegative()) {
			throw new IllegalArgumentException("app.audit.retention must be a positive period, for example P1Y");
		}
		this.retention = retention;
		this.timeZone = timeZone;
	}

	public ZoneId timeZone() {
		return timeZone;
	}

	/** Les événements strictement antérieurs à cet instant ne sont plus conservés. */
	public Instant retainedSince(Instant now) {
		return now.atZone(timeZone).minus(retention).toInstant();
	}

	Instant startOfDay(LocalDate date) {
		return date == null ? null : date.atStartOfDay(timeZone).toInstant();
	}
}
