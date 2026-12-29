package com.galactique.gestionecole.security.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.security.application.PhoneAccessException.Reason;
import com.galactique.gestionecole.security.domain.PhoneAccessRepository;
import com.galactique.gestionecole.security.domain.PhoneAccessRepository.Purpose;
import com.galactique.gestionecole.security.domain.UserAccount;
import com.galactique.gestionecole.security.domain.UserAccountRepository;
import com.galactique.gestionecole.shared.PhoneNumbers;
import com.galactique.gestionecole.shared.mail.BackgroundMail;
import com.galactique.gestionecole.shared.sms.SmsGateway;

/**
 * Connexion des parents avec leur numéro et un code reçu par SMS. Réservée aux comptes uniquement parents : un SMS
 * protège moins bien qu'un mot de passe et ne doit pas ouvrir les droits d'un employé.
 */
@Service
public class PhoneAccessService {
	/** Identifiant interne d'un compte ouvert par l'école sans e-mail. */
	public static final String PHONE_ONLY_PREFIX = "guardian-";
	private static final String PARENT_ROLE = "PARENT";
	private static final Duration CODE_TTL = Duration.ofMinutes(10);
	private static final Duration WINDOW = Duration.ofHours(1);
	private static final Duration PAUSE = Duration.ofSeconds(60);
	private static final int MAX_CODES_PER_PHONE = 5;
	private static final int MAX_ATTEMPTS = 5;
	private static final SecureRandom RANDOM = new SecureRandom();

	public record PhoneAccess(String phone, boolean available, boolean passwordless) { }

	private final PhoneAccessRepository phones;
	private final UserAccountRepository accounts;
	private final SmsGateway sms;
	private final BackgroundMail background;
	private final Clock clock;
	private final int maxCodesPerHour;

	public PhoneAccessService(PhoneAccessRepository phones, UserAccountRepository accounts, SmsGateway sms, BackgroundMail background, Clock clock,
		@Value("${app.sms.max-codes-per-hour}") int maxCodesPerHour) {
		this.phones = phones;
		this.accounts = accounts;
		this.sms = sms;
		this.background = background;
		this.clock = clock;
		this.maxCodesPerHour = maxCodesPerHour;
	}

	public boolean available() { return sms.available(); }

	/** Tout se fait en arrière-plan : ni la réponse ni sa durée ne disent si le numéro ouvre un compte. */
	public void requestLoginCode(String input) {
		requireAvailable();
		String phone = normalize(input);
		background.submit("phone login code", () -> phones.findAccount(phone).flatMap(accounts::findById).filter(PhoneAccessService::parentOnly)
			.filter(account -> mayReceiveCode(phone)).ifPresent(account -> sendCode(account.id(), phone, Purpose.LOGIN)));
	}

	/** Compte ouvert par ce code, ou vide. Un essai manqué reste compté. */
	@Transactional
	public Optional<UserAccount> login(String input, String code) {
		return PhoneNumbers.mobile(input).flatMap(phone -> consume(phone, Purpose.LOGIN, code)
			.filter(account -> phones.findAccount(phone).filter(account::equals).isPresent()))
			.flatMap(accounts::findById).filter(PhoneAccessService::parentOnly);
	}

	@Transactional(readOnly = true)
	public PhoneAccess find(String username) {
		var account = account(username);
		return new PhoneAccess(phones.findPhone(account.id()).orElse(null), available() && parentOnly(account), passwordless(account));
	}

	public void requestLinkCode(String username, String input) {
		requireAvailable();
		String phone = normalize(input);
		var account = requireParent(username);
		if (!mayReceiveCode(phone)) {
			throw new PhoneAccessException(Reason.TOO_MANY_CODES);
		}
		try {
			sendCode(account.id(), phone, Purpose.LINK);
		} catch (org.springframework.web.client.RestClientException exception) {
			throw new PhoneAccessException(Reason.SMS_NOT_SENT);
		}
	}

	@Transactional(noRollbackFor = PhoneAccessException.class)
	public void confirmLink(String username, String input, String code) {
		String phone = normalize(input);
		var account = requireParent(username);
		if (consume(phone, Purpose.LINK, code).filter(account.id()::equals).isEmpty()) {
			throw new PhoneAccessException(Reason.INVALID_CODE);
		}
		grant(account.id(), phone);
	}

	@Transactional
	public void remove(String username) {
		var account = account(username);
		if (passwordless(account)) {
			throw new PhoneAccessException(Reason.PHONE_IS_ONLY_ACCESS);
		}
		phones.revoke(account.id());
	}

	public Optional<UUID> findAccount(String phone) { return phones.findAccount(phone); }

	/** Le numéro n'est pas encore prouvé : la connexion exigera de toute façon le code reçu sur ce numéro. */
	@Transactional
	public void grant(UUID accountId, String phone) {
		if (phones.findAccount(phone).filter(owner -> !owner.equals(accountId)).isPresent()) {
			throw new PhoneAccessException(Reason.PHONE_IN_USE);
		}
		phones.grant(accountId, phone, clock.instant());
	}

	public void requireAvailable() {
		if (!available()) {
			throw new PhoneAccessException(Reason.PHONE_LOGIN_UNAVAILABLE);
		}
	}

	public static String normalize(String input) { return PhoneNumbers.mobile(input).orElseThrow(() -> new PhoneAccessException(Reason.INVALID_PHONE)); }

	private boolean mayReceiveCode(String phone) {
		Instant now = clock.instant();
		return phones.countCodes(phone, now.minus(PAUSE)) == 0 && phones.countCodes(phone, now.minus(WINDOW)) < MAX_CODES_PER_PHONE
			&& phones.countCodes(now.minus(WINDOW)) < maxCodesPerHour;
	}

	private void sendCode(UUID accountId, String phone, Purpose purpose) {
		Instant now = clock.instant();
		String code = String.format("%06d", RANDOM.nextInt(1_000_000));
		UUID id = UUID.randomUUID();
		phones.deleteCodesBefore(now.minus(Duration.ofDays(1)));
		phones.saveCode(id, accountId, phone, purpose, hash(id, code), now, now.plus(CODE_TTL));
		try {
			sms.send(phone, "Gestion Ecole : votre code est " + code + ". Valable 10 minutes. Ne le communiquez a personne.");
		} catch (RuntimeException exception) {
			phones.deleteCode(id);
			throw exception;
		}
	}

	private Optional<UUID> consume(String phone, Purpose purpose, String code) {
		var latest = phones.lockLatest(phone, purpose).filter(item -> item.attempts() < MAX_ATTEMPTS && item.expiresAt().isAfter(clock.instant()));
		if (latest.isEmpty() || code == null) {
			return Optional.empty();
		}
		boolean valid = MessageDigest.isEqual(latest.get().hash().getBytes(StandardCharsets.US_ASCII), hash(latest.get().id(), code.strip()).getBytes(StandardCharsets.US_ASCII));
		phones.recordAttempt(latest.get().id(), valid);
		return valid ? Optional.of(latest.get().accountId()) : Optional.empty();
	}

	private UserAccount account(String username) { return accounts.findByUsername(username).orElseThrow(() -> new PhoneAccessException(Reason.NOT_A_PARENT_ACCOUNT)); }

	private UserAccount requireParent(String username) {
		var account = account(username);
		if (!parentOnly(account)) {
			throw new PhoneAccessException(Reason.NOT_A_PARENT_ACCOUNT);
		}
		return account;
	}

	private static boolean parentOnly(UserAccount account) {
		return account.enabled() && !account.locked() && account.roles().stream().allMatch(role -> PARENT_ROLE.equals(role.code()));
	}

	public static boolean passwordless(UserAccount account) { return account.username().startsWith(PHONE_ONLY_PREFIX) && !account.username().contains("@"); }

	private static String hash(UUID id, String code) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest((id + ":" + code).getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is not available", exception);
		}
	}
}
