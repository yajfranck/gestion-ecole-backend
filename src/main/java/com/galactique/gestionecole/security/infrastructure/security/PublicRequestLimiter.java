package com.galactique.gestionecole.security.infrastructure.security;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpServletRequest;

/** Limite par adresse des routes publiques qui envoient un e-mail : un seul client ne peut pas épuiser le plafond commun. */
@Component
public class PublicRequestLimiter {
	private static final Duration WINDOW = Duration.ofHours(1);

	private final LoginAttemptLimiter counters;
	private final int maxPerHour;

	public PublicRequestLimiter(LoginAttemptLimiter counters,
		@Value("${app.security.public-requests.max-per-address-per-hour:30}") int maxPerHour) {
		this.counters = counters;
		this.maxPerHour = maxPerHour;
	}

	/** Compte la requête, ou la refuse si l'adresse a atteint sa limite pour cette opération. */
	public void acquire(String operation, HttpServletRequest request) {
		ClientAddress.of(request).ifPresent(address -> {
			String key = "public:" + operation + ":" + address;
			counters.blockedFor(key, maxPerHour).ifPresent(wait -> {
				throw new TooManyPublicRequestsException(wait);
			});
			counters.record(key, WINDOW);
		});
	}
}
