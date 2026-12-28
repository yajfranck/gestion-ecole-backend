package com.galactique.gestionecole.technicaladmins.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.security.application.CallerScopeService;
import com.galactique.gestionecole.security.application.PasswordPolicy;
import com.galactique.gestionecole.security.domain.SecurityAccountProvisioner;
import com.galactique.gestionecole.security.domain.UserAccountRepository;
import com.galactique.gestionecole.shared.mail.AfterCommitMail;
import com.galactique.gestionecole.technicaladmins.application.TechnicalAdminConflictException.Reason;
import com.galactique.gestionecole.technicaladmins.domain.TechnicalAdmin;
import com.galactique.gestionecole.technicaladmins.domain.TechnicalAdminRepository;

/** Administrateurs techniques de la plateforme : invitation par e-mail, activation et retrait de l'accès. */
@Service
public class TechnicalAdminService {
	private static final Duration INVITATION_TTL = Duration.ofHours(48);
	private static final int TOKEN_BYTES = 32;
	private static final int MAX_TOKEN_LENGTH = 100;
	private static final SecureRandom RANDOM = new SecureRandom();

	private final TechnicalAdminRepository admins;
	private final UserAccountRepository accounts;
	private final SecurityAccountProvisioner provisioner;
	private final CallerScopeService callerScope;
	private final TechnicalAdminMailer mailer;
	private final AfterCommitMail mail;
	private final Clock clock;

	public TechnicalAdminService(TechnicalAdminRepository admins, UserAccountRepository accounts,
		SecurityAccountProvisioner provisioner, CallerScopeService callerScope, TechnicalAdminMailer mailer, AfterCommitMail mail,
		Clock clock) {
		this.admins = admins;
		this.accounts = accounts;
		this.provisioner = provisioner;
		this.callerScope = callerScope;
		this.mailer = mailer;
		this.mail = mail;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public List<TechnicalAdmin> findAll(String caller) {
		callerScope.requirePlatformScope(caller);
		return admins.findAll();
	}

	/** Si l'e-mail échoue, la fiche reste enregistrée et l'invitation peut être renvoyée. */
	public TechnicalAdmin invite(String firstName, String lastName, String email, String caller) {
		callerScope.requirePlatformScope(caller);
		return mail.execute(() -> {
			String address = email.strip().toLowerCase(Locale.ROOT);
			if (admins.findByEmail(address).isPresent()) {
				throw new TechnicalAdminConflictException(Reason.EMAIL_ALREADY_USED);
			}
			requireNoAccount(address);
			TechnicalAdmin admin = new TechnicalAdmin(UUID.randomUUID(), firstName.strip(), lastName.strip(), address, null, true,
				null, null, caller, now());
			try {
				admins.save(admin);
			} catch (DataIntegrityViolationException exception) {
				throw new TechnicalAdminConflictException(Reason.EMAIL_ALREADY_USED);
			}
			return sendInvitation(admin);
		});
	}

	/** Le nouveau lien remplace le précédent. */
	public TechnicalAdmin resendInvitation(UUID id, String caller) {
		callerScope.requirePlatformScope(caller);
		return mail.execute(() -> {
			TechnicalAdmin admin = require(id);
			if (admin.userAccountId() != null) {
				throw new TechnicalAdminConflictException(Reason.ALREADY_ACTIVATED);
			}
			if (!admin.enabled()) {
				throw new TechnicalAdminConflictException(Reason.INVALID_STATE);
			}
			requireNoAccount(admin.email());
			return sendInvitation(admin);
		});
	}

	private TechnicalAdmin sendInvitation(TechnicalAdmin admin) {
		byte[] bytes = new byte[TOKEN_BYTES];
		RANDOM.nextBytes(bytes);
		String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		String tokenHash = hash(token);
		Instant expiresAt = now().plus(INVITATION_TTL);
		admins.setInvitation(admin.id(), tokenHash, expiresAt);
		mail.send(() -> mailer.sendInvitation(admin.email(), admin.firstName(), token), () -> { },
			() -> admins.restoreInvitation(admin.id(), tokenHash, admin.invitationTokenHash(), admin.invitationExpiresAt()));
		return new TechnicalAdmin(admin.id(), admin.firstName(), admin.lastName(), admin.email(), null, true, tokenHash, expiresAt,
			admin.createdBy(), admin.createdAt());
	}

	@Transactional
	public void acceptInvitation(String token, String password) {
		PasswordPolicy.require(password);
		if (token == null || token.isBlank() || token.length() > MAX_TOKEN_LENGTH) {
			throw new InvalidTechnicalAdminInvitationException();
		}
		TechnicalAdmin admin = admins.findByTokenHashForUpdate(hash(token.strip()))
			.filter(item -> item.enabled() && item.userAccountId() == null && item.invitationExpiresAt().isAfter(clock.instant()))
			.orElseThrow(InvalidTechnicalAdminInvitationException::new);
		// L'adresse a pu recevoir un compte par une autre voie depuis l'envoi du lien.
		if (accounts.findByUsername(admin.email()).isPresent()) {
			throw new InvalidTechnicalAdminInvitationException();
		}
		admins.activate(admin.id(), provisioner.createTechnicalAdminAccount(admin.email(), password));
	}

	/** Retire l'accès aussitôt, sessions comprises. Une invitation en attente ne peut plus être acceptée. */
	@Transactional
	public void disable(UUID id, String caller) {
		callerScope.requirePlatformScope(caller);
		TechnicalAdmin admin = require(id);
		if (!admin.enabled()) {
			throw new TechnicalAdminConflictException(Reason.INVALID_STATE);
		}
		admins.setEnabled(id, false);
		if (admin.userAccountId() != null) {
			provisioner.revokeTechnicalAdminAccess(admin.userAccountId());
		}
	}

	@Transactional
	public void reactivate(UUID id, String caller) {
		callerScope.requirePlatformScope(caller);
		TechnicalAdmin admin = require(id);
		if (admin.enabled()) {
			throw new TechnicalAdminConflictException(Reason.INVALID_STATE);
		}
		admins.setEnabled(id, true);
		if (admin.userAccountId() != null) {
			provisioner.restoreTechnicalAdminAccess(admin.userAccountId());
		}
	}

	private TechnicalAdmin require(UUID id) {
		return admins.findByIdForUpdate(id).orElseThrow(TechnicalAdminNotFoundException::new);
	}

	private void requireNoAccount(String email) {
		if (accounts.findByUsername(email).isPresent()) {
			throw new TechnicalAdminConflictException(Reason.EMAIL_ALREADY_USED);
		}
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

	private static String hash(String token) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is not available", exception);
		}
	}
}
