package com.galactique.gestionecole.security.infrastructure.security;

import java.time.Duration;
import java.util.Comparator;
import java.util.Optional;
import java.util.stream.Stream;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Freine les essais de mots de passe sans permettre à un tiers de bloquer un compte : le seuil courant vise un
 * identifiant depuis une adresse. Deux plafonds plus hauts couvrent les essais répartis sur plusieurs adresses et
 * une adresse qui parcourt de nombreux identifiants.
 */
@Component
public class LoginGuard {
	private final LoginAttemptLimiter attempts;
	private final int maxFailures;
	private final int maxFailuresPerLogin;
	private final int maxFailuresPerAddress;

	public LoginGuard(LoginAttemptLimiter attempts,
		@Value("${app.security.login.max-failures:10}") int maxFailures,
		@Value("${app.security.login.max-failures-per-login:100}") int maxFailuresPerLogin,
		@Value("${app.security.login.max-failures-per-address:100}") int maxFailuresPerAddress) {
		this.attempts = attempts;
		this.maxFailures = maxFailures;
		this.maxFailuresPerLogin = maxFailuresPerLogin;
		this.maxFailuresPerAddress = maxFailuresPerAddress;
	}

	/** Durée d'attente restante si l'un des seuils est atteint. */
	public Optional<Duration> blockedFor(String login, Optional<String> address) {
		return Stream.of(attempts.blockedFor(pair(login, address), maxFailures),
				attempts.blockedFor(login(login), maxFailuresPerLogin),
				address.flatMap(value -> attempts.blockedFor(address(value), maxFailuresPerAddress)))
			.flatMap(Optional::stream).max(Comparator.naturalOrder());
	}

	public void recordFailure(String login, Optional<String> address) {
		attempts.recordFailure(pair(login, address));
		attempts.recordFailure(login(login));
		address.ifPresent(value -> attempts.recordFailure(address(value)));
	}

	/** Le compteur de l'adresse est conservé : se connecter à son propre compte ne permet pas de reprendre les essais. */
	public void reset(String login, Optional<String> address) {
		attempts.reset(pair(login, address));
		attempts.reset(login(login));
	}

	// Préfixes distincts : un identifiant saisi ne peut pas viser le compteur d'une adresse.
	private static String pair(String login, Optional<String> address) {
		return "pair:" + address.orElse("internal") + "|" + login.strip();
	}

	private static String login(String login) {
		return "login:" + login.strip();
	}

	private static String address(String address) {
		return "address:" + address;
	}
}
