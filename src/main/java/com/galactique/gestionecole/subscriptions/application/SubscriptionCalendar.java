package com.galactique.gestionecole.subscriptions.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Jour de facturation, commun à toutes les écoles. */
@Component
public class SubscriptionCalendar {
	private final Clock clock;
	private final ZoneId zone;

	public SubscriptionCalendar(Clock clock, @Value("${app.subscriptions.zone-id:UTC}") String zoneId) {
		this.clock = clock;
		this.zone = ZoneId.of(zoneId);
	}

	public LocalDate today() {
		return LocalDate.now(clock.withZone(zone));
	}

	public Instant now() {
		return clock.instant();
	}
}
