package com.galactique.gestionecole.security.infrastructure.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Freine les essais de mots de passe par identifiant, que le compte existe ou non. Les compteurs sont en base :
 * ils sont communs à toutes les instances et survivent à un redémarrage. Seule l'empreinte de l'identifiant est
 * conservée.
 */
@Component
public class LoginAttemptLimiter {
	private static final int MAX_WRITE_ATTEMPTS = 5;

	private final JdbcTemplate jdbc;
	private final TransactionTemplate separateTransaction;
	private final Clock clock;
	private final int maxFailures;
	private final Duration window;

	public LoginAttemptLimiter(JdbcTemplate jdbc, PlatformTransactionManager transactionManager, Clock clock,
		@Value("${app.security.login.max-failures:10}") int maxFailures,
		@Value("${app.security.login.failure-window:PT15M}") Duration window) {
		this.jdbc = jdbc;
		// Un échec reste compté même si la requête qui l'a produit est annulée.
		this.separateTransaction = new TransactionTemplate(transactionManager);
		this.separateTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
		this.clock = clock;
		this.maxFailures = maxFailures;
		this.window = window;
	}

	/** Durée d'attente restante si l'identifiant est bloqué. */
	public Optional<Duration> blockedFor(String login) {
		return blockedFor(login, maxFailures);
	}

	/** Même contrôle avec un autre seuil, pour un compteur nommé. */
	Optional<Duration> blockedFor(String login, int limit) {
		Instant now = clock.instant();
		return jdbc.query("SELECT expires_at FROM login_attempts WHERE login_hash = ? AND failure_count >= ?",
			(rs, row) -> rs.getTimestamp("expires_at").toInstant(), key(login), limit).stream().findFirst()
			.map(expiresAt -> Duration.between(now, expiresAt)).filter(Duration::isPositive);
	}

	/** Compte un échec ; la fenêtre commence au premier échec et ne se prolonge pas. */
	public void recordFailure(String login) {
		record(login, window);
	}

	void record(String login, Duration window) {
		String key = key(login);
		Timestamp now = Timestamp.from(clock.instant());
		Timestamp expiresAt = Timestamp.from(now.toInstant().plus(window));
		for (int attempt = 0; attempt < MAX_WRITE_ATTEMPTS; attempt++) {
			Boolean recorded = separateTransaction.execute(status -> increment(key, now, expiresAt) || insert(key, expiresAt));
			if (Boolean.TRUE.equals(recorded)) {
				return;
			}
			// Une autre instance vient de créer la ligne : l'incrément suivant la trouvera.
		}
		throw new IllegalStateException("Login failure could not be recorded");
	}

	public void reset(String login) {
		separateTransaction.executeWithoutResult(status ->
			jdbc.update("DELETE FROM login_attempts WHERE login_hash = ?", key(login)));
	}

	@Scheduled(fixedDelayString = "${app.security.login.purge-interval:PT1H}",
		initialDelayString = "${app.security.login.purge-interval:PT1H}")
	public void purgeExpired() {
		separateTransaction.executeWithoutResult(status ->
			jdbc.update("DELETE FROM login_attempts WHERE expires_at <= ?", Timestamp.from(clock.instant())));
	}

	/** Une seule instruction : le verrou de ligne rend le compteur exact entre requêtes simultanées. */
	private boolean increment(String key, Timestamp now, Timestamp expiresAt) {
		return jdbc.update("""
			UPDATE login_attempts SET failure_count = CASE WHEN expires_at <= ? THEN 1 ELSE failure_count + 1 END,
				expires_at = CASE WHEN expires_at <= ? THEN ? ELSE expires_at END
			WHERE login_hash = ?
			""", now, now, expiresAt, key) > 0;
	}

	private boolean insert(String key, Timestamp expiresAt) {
		return jdbc.update("INSERT INTO login_attempts (login_hash, failure_count, expires_at) VALUES (?, 1, ?)"
			+ " ON CONFLICT DO NOTHING", key, expiresAt) > 0;
	}

	private static String key(String login) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
				.digest(login.strip().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is not available", exception);
		}
	}
}
