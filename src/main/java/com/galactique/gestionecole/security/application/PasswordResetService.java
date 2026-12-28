package com.galactique.gestionecole.security.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.security.domain.PasswordReset;
import com.galactique.gestionecole.security.domain.PasswordResetRepository;
import com.galactique.gestionecole.security.domain.SecurityAccountProvisioner;
import com.galactique.gestionecole.security.domain.UserAccountRepository;
import com.galactique.gestionecole.shared.mail.AfterCommitMail;
import com.galactique.gestionecole.shared.mail.BackgroundMail;

/** Mot de passe oublié : lien à usage unique envoyé à l'adresse du compte. */
@Service
public class PasswordResetService {
	private static final Duration LINK_TTL = Duration.ofHours(1);
	private static final Duration WINDOW = Duration.ofHours(1);
	private static final int MAX_PER_ACCOUNT = 3;
	private static final int TOKEN_BYTES = 32;
	private static final int MAX_TOKEN_LENGTH = 100;
	private static final SecureRandom RANDOM = new SecureRandom();

	private final PasswordResetRepository resets;
	private final UserAccountRepository accounts;
	private final SecurityAccountProvisioner provisioner;
	private final PasswordResetMailer mailer;
	private final AfterCommitMail mail;
	private final BackgroundMail background;
	private final Clock clock;

	public PasswordResetService(PasswordResetRepository resets, UserAccountRepository accounts,
		SecurityAccountProvisioner provisioner, PasswordResetMailer mailer, AfterCommitMail mail, BackgroundMail background,
		Clock clock) {
		this.resets = resets;
		this.accounts = accounts;
		this.provisioner = provisioner;
		this.mailer = mailer;
		this.mail = mail;
		this.background = background;
		this.clock = clock;
	}

	/** La recherche du compte se fait aussi en arrière-plan : ni la réponse ni sa durée ne révèlent si l'adresse est connue. */
	public void request(String email) {
		String address = email.strip().toLowerCase(Locale.ROOT);
		background.submit("password reset", () -> mail.execute(() -> {
			prepare(address);
			return null;
		}));
	}

	private void prepare(String address) {
		Instant now = clock.instant();
		var account = accounts.findByUsername(address).filter(item -> item.enabled() && !item.locked());
		if (account.isEmpty() || resets.countSince(account.get().id(), now.minus(WINDOW)) >= MAX_PER_ACCOUNT) {
			return;
		}
		resets.deleteExpiredBefore(now.minus(WINDOW));
		byte[] bytes = new byte[TOKEN_BYTES];
		RANDOM.nextBytes(bytes);
		String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		UUID id = UUID.randomUUID();
		resets.save(new PasswordReset(id, account.get().id(), address, hash(token), now, now.plus(LINK_TTL), null));
		mail.send(() -> mailer.sendResetLink(address, token), () -> { }, () -> resets.delete(id));
	}

	/** Change le mot de passe et ferme toutes les sessions. Retourne l'identifiant du compte. */
	@Transactional
	public String confirm(String token, String newPassword) {
		PasswordPolicy.require(newPassword);
		if (token == null || token.isBlank() || token.length() > MAX_TOKEN_LENGTH) {
			throw new InvalidPasswordResetException();
		}
		Instant now = clock.instant();
		PasswordReset reset = resets.findByTokenHashForUpdate(hash(token.strip()))
			.filter(item -> item.usedAt() == null && item.expiresAt().isAfter(now))
			.orElseThrow(InvalidPasswordResetException::new);
		if (!provisioner.resetPassword(reset.userAccountId(), reset.email(), newPassword)) {
			throw new InvalidPasswordResetException();
		}
		return reset.email();
	}

	private static String hash(String token) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is not available", exception);
		}
	}
}
