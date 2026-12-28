package com.galactique.gestionecole.admissions.application;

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

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.admissions.domain.ParentRegistration;
import com.galactique.gestionecole.admissions.domain.ParentRegistrationRepository;
import com.galactique.gestionecole.guardians.domain.GuardianRepository;
import com.galactique.gestionecole.security.domain.SecurityAccountProvisioner;
import com.galactique.gestionecole.security.domain.UserAccountRepository;
import com.galactique.gestionecole.shared.mail.AfterCommitMail;

/** Création d'un compte parent sans invitation d'école. Le compte obtenu ne donne accès à aucun établissement. */
@Service
public class ParentRegistrationService {
	private static final Duration LINK_TTL = Duration.ofHours(24);
	private static final Duration WINDOW = Duration.ofHours(1);
	private static final int MAX_PER_EMAIL = 3;
	private static final SecureRandom RANDOM = new SecureRandom();

	private final ParentRegistrationRepository registrations;
	private final UserAccountRepository accounts;
	private final GuardianRepository guardians;
	private final SecurityAccountProvisioner provisioner;
	private final AdmissionMailer mailer;
	private final AfterCommitMail mail;
	private final Clock clock;
	private final int maxPerHour;

	public ParentRegistrationService(ParentRegistrationRepository registrations, UserAccountRepository accounts,
		GuardianRepository guardians, SecurityAccountProvisioner provisioner, AdmissionMailer mailer, AfterCommitMail mail, Clock clock,
		@Value("${app.admissions.max-registrations-per-hour}") int maxPerHour) {
		this.registrations = registrations;
		this.accounts = accounts;
		this.guardians = guardians;
		this.provisioner = provisioner;
		this.mailer = mailer;
		this.mail = mail;
		this.clock = clock;
		this.maxPerHour = maxPerHour;
	}

	/** Se comporte de la même façon que l'adresse soit connue ou non : seul l'e-mail reçu diffère. Un envoi en échec ne laisse aucune trace. */
	public void register(String firstName, String lastName, String email, String phone) {
		mail.execute(() -> {
			prepare(firstName, lastName, email, phone);
			return null;
		});
	}

	private void prepare(String firstName, String lastName, String email, String phone) {
		Instant now = clock.instant();
		String address = email.strip().toLowerCase(Locale.ROOT);
		if (registrations.countSince(now.minus(WINDOW)) >= maxPerHour) {
			throw new TooManyRegistrationsException();
		}
		if (registrations.countSince(address, now.minus(WINDOW)) >= MAX_PER_EMAIL) {
			return;
		}
		registrations.deleteExpiredBefore(now.minus(WINDOW));
		byte[] bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		UUID id = UUID.randomUUID();
		registrations.save(new ParentRegistration(id, firstName.strip(), lastName.strip(), address, phone.strip(),
			hash(token), now, now.plus(LINK_TTL), null));
		Runnable message;
		if (accounts.findByUsername(address).isPresent()) {
			message = () -> mailer.sendAccountExists(address);
		} else if (guardians.findByEmail(address).isPresent()) {
			message = () -> mailer.sendInvitationPending(address);
		} else {
			message = () -> mailer.sendRegistration(address, token);
		}
		mail.send(message, () -> { }, () -> registrations.delete(id));
	}

	@Transactional
	public void confirm(String token, String password) {
		if (password.length() < 12 || password.isBlank() || password.getBytes(StandardCharsets.UTF_8).length > 72) {
			throw new AdmissionException(AdmissionException.Reason.INVALID_REQUEST, "Password must contain 12 characters and at most 72 bytes");
		}
		Instant now = clock.instant();
		ParentRegistration registration = registrations.findByTokenHashForUpdate(hash(token))
			.filter(item -> item.confirmedAt() == null && item.expiresAt().isAfter(now))
			.orElseThrow(InvalidParentRegistrationException::new);
		// L'adresse a pu être invitée ou activée par une école depuis l'envoi du lien.
		if (accounts.findByUsername(registration.email()).isPresent() || guardians.findByEmail(registration.email()).isPresent()) {
			throw new InvalidParentRegistrationException();
		}
		try {
			UUID account = provisioner.createGuardianAccount(registration.email(), password);
			UUID guardian = guardians.save(registration.firstName(), registration.lastName(), registration.email(),
				registration.phone()).id();
			guardians.attachUserAccount(guardian, account);
		} catch (DataIntegrityViolationException exception) {
			throw new InvalidParentRegistrationException();
		}
		registrations.confirm(registration.id(), registration.email(), now);
	}

	private static String hash(String token) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is not available", exception);
		}
	}
}
