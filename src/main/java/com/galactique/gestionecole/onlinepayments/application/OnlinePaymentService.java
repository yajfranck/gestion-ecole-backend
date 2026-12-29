package com.galactique.gestionecole.onlinepayments.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.modules.domain.SchoolModule;
import com.galactique.gestionecole.onlinepayments.application.OnlinePayment.Status;
import com.galactique.gestionecole.onlinepayments.application.OnlinePaymentException.Reason;
import com.galactique.gestionecole.onlinepayments.application.OnlinePaymentGateway.State;
import com.galactique.gestionecole.onlinepayments.application.OnlinePaymentRepository.Account;
import com.galactique.gestionecole.security.application.CallerScopeService;
import com.galactique.gestionecole.shared.PhoneNumbers;
import com.galactique.gestionecole.tuition.application.PaymentOrderBlockedException;
import com.galactique.gestionecole.tuition.application.PaymentRuleException;
import com.galactique.gestionecole.tuition.application.TuitionConflictException;
import com.galactique.gestionecole.tuition.application.TuitionNotFoundException;
import com.galactique.gestionecole.tuition.application.TuitionPaymentRecorder;
import com.galactique.gestionecole.tuition.application.TuitionValidationException;

/**
 * Paiement mobile des frais scolaires. Seul l'état lu chez le prestataire, avec la clé de l'école, fait foi : ni le retour
 * du navigateur ni l'application du parent n'inscrivent un versement. Les appels au prestataire se font hors transaction.
 */
@Service
public class OnlinePaymentService {
	private static final Logger logger = LoggerFactory.getLogger(OnlinePaymentService.class);
	/** Moyen de paiement de l'école, puis canal du prestataire. */
	private static final Map<String, String> CHANNELS = new LinkedHashMap<>(Map.of("ORANGE_MONEY", "cm.orange", "MTN_MOBILE_MONEY", "cm.mtn"));
	private static final String CURRENCY = "XAF";
	private static final BigDecimal MINIMUM = new BigDecimal(100);
	private static final String ACTOR = "notchpay";
	private static final Duration FIRST_CHECK = Duration.ofSeconds(15);
	private static final Duration PARENT_PAUSE = Duration.ofSeconds(5);
	private static final int LIST = 100;

	public record Method(String code, String name) { }

	/** {@code expectedAmount} : montant de la prochaine échéance ; {@code partialAllowed} : un montant inférieur est accepté. */
	public record Options(boolean available, List<Method> methods, BigDecimal balance, BigDecimal expectedAmount, String currency, boolean partialAllowed,
		OnlinePayment pending) { }

	public record Settings(boolean encryptionReady, Account account, int toReview) { }

	private final OnlinePaymentRepository payments;
	private final OnlinePaymentGateway gateway;
	private final KeyCipher cipher;
	private final TuitionPaymentRecorder recorder;
	private final LicenseApplicationService licenses;
	private final CallerScopeService scope;
	private final TransactionTemplate transaction;
	private final Clock clock;
	private final boolean testKeysAllowed;
	private final String clientUrl;

	public OnlinePaymentService(OnlinePaymentRepository payments, OnlinePaymentGateway gateway, KeyCipher cipher, TuitionPaymentRecorder recorder,
		LicenseApplicationService licenses, CallerScopeService scope, PlatformTransactionManager transactions, Clock clock,
		@Value("${app.online-payments.test-keys-allowed}") boolean testKeysAllowed, @Value("${app.documents.client-url}") String clientUrl) {
		this.payments = payments;
		this.gateway = gateway;
		this.cipher = cipher;
		this.recorder = recorder;
		this.licenses = licenses;
		this.scope = scope;
		this.transaction = new TransactionTemplate(transactions);
		this.clock = clock;
		this.testKeysAllowed = testKeysAllowed;
		this.clientUrl = clientUrl;
	}

	// --- École ---

	public Settings findSettings(UUID school, String username) {
		scope.requireEstablishment(username, school);
		return new Settings(cipher.available(), payments.findActiveAccount(school).orElse(null), payments.countToReview(school));
	}

	public Settings saveKey(UUID school, String input, String username) {
		scope.requireEstablishment(username, school);
		if (!cipher.available()) {
			throw new OnlinePaymentException(Reason.ENCRYPTION_NOT_CONFIGURED);
		}
		String key = input.strip();
		boolean test = key.toLowerCase(java.util.Locale.ROOT).contains("test");
		if (test && !testKeysAllowed) {
			throw new OnlinePaymentException(Reason.TEST_KEY_REFUSED);
		}
		if (!accepts(key)) {
			throw new OnlinePaymentException(Reason.INVALID_KEY);
		}
		UUID id = UUID.randomUUID();
		var account = new Account(id, school, cipher.encrypt(key, id), key.substring(key.length() - 4), test, username, clock.instant());
		transaction.executeWithoutResult(status -> payments.replaceAccount(school, account));
		return findSettings(school, username);
	}

	public void removeKey(UUID school, String username) {
		scope.requireEstablishment(username, school);
		transaction.executeWithoutResult(status -> payments.replaceAccount(school, null));
	}

	public List<OnlinePayment> findForSchool(UUID school, Status status, String username) {
		scope.requireEstablishment(username, school);
		return payments.findForSchool(school, status, LIST);
	}

	/** Nouvel essai d'inscription d'un versement déjà débité, par exemple après correction du frais. */
	public OnlinePayment retry(UUID school, UUID id, String username) {
		var payment = requireReviewable(school, id, username);
		if ("AMOUNT_MISMATCH".equals(payment.issue())) {
			throw new OnlinePaymentException(Reason.NOT_REVIEWABLE);
		}
		record(id, Status.TO_REVIEW);
		return payments.find(id).orElseThrow();
	}

	/** L'école a remboursé ou inscrit le versement autrement. */
	public OnlinePayment resolve(UUID school, UUID id, String note, String username) {
		requireReviewable(school, id, username);
		transaction.executeWithoutResult(status -> {
			if (payments.lock(id).orElseThrow().status() != Status.TO_REVIEW) {
				throw new OnlinePaymentException(Reason.NOT_REVIEWABLE);
			}
			payments.resolve(id, username, note.strip());
		});
		return payments.find(id).orElseThrow();
	}

	private OnlinePayment requireReviewable(UUID school, UUID id, String username) {
		scope.requireEstablishment(username, school);
		return payments.find(id).filter(payment -> payment.establishmentId().equals(school)).filter(payment -> payment.status() == Status.TO_REVIEW)
			.orElseThrow(() -> new OnlinePaymentException(Reason.NOT_REVIEWABLE));
	}

	// --- Parent : l'appelant a déjà vérifié le lien avec l'enfant et son inscription ---

	public Options findOptions(UUID school, UUID year, UUID student, UUID charge) {
		var terms = recorder.terms(school, student, year, charge);
		var methods = CHANNELS.keySet().stream().flatMap(code -> terms.methods().stream().filter(method -> method.code().equals(code)))
			.map(method -> new Method(method.code(), method.name())).toList();
		boolean available = open(school) && CURRENCY.equals(terms.currency()) && terms.payable() && !methods.isEmpty() && terms.balance().compareTo(MINIMUM) >= 0;
		return new Options(available, methods, terms.balance(), terms.expectedAmount(), terms.currency(), terms.partialAllowed(), payments.findPending(charge).orElse(null));
	}

	public List<OnlinePayment> findForStudent(UUID school, UUID year, UUID student) { return payments.findForStudent(school, student, year, LIST); }

	public OnlinePayment start(UUID school, UUID year, UUID student, UUID charge, BigDecimal amount, String method, String input, String username) {
		if (!open(school)) {
			throw new OnlinePaymentException(Reason.ONLINE_PAYMENT_UNAVAILABLE);
		}
		if (!CHANNELS.containsKey(method)) {
			throw new OnlinePaymentException(Reason.METHOD_UNAVAILABLE);
		}
		String phone = PhoneNumbers.mobile(input).filter(value -> value.startsWith("+2376")).orElseThrow(() -> new OnlinePaymentException(Reason.INVALID_PHONE));
		if (amount.stripTrailingZeros().scale() > 0 || amount.compareTo(MINIMUM) < 0) {
			throw new OnlinePaymentException(Reason.INVALID_AMOUNT);
		}
		// Un paiement abandonné ou refusé ne doit pas bloquer le suivant.
		payments.findPending(charge).ifPresent(this::check);
		var account = payments.findActiveAccount(school).orElseThrow();
		Instant now = clock.instant();
		var created = transaction.execute(status -> {
			var terms = recorder.lockTerms(school, student, year, charge);
			if (!CURRENCY.equals(terms.currency())) {
				throw new OnlinePaymentException(Reason.ONLINE_PAYMENT_UNAVAILABLE);
			}
			if (terms.methods().stream().noneMatch(item -> item.code().equals(method))) {
				throw new OnlinePaymentException(Reason.METHOD_UNAVAILABLE);
			}
			if (amount.compareTo(terms.balance()) > 0) {
				throw new OnlinePaymentException(Reason.INVALID_AMOUNT);
			}
			recorder.requirePayable(school, student, year, charge, amount);
			if (payments.findPending(charge).isPresent()) {
				throw new OnlinePaymentException(Reason.PAYMENT_IN_PROGRESS);
			}
			var payment = new OnlinePayment(UUID.randomUUID(), school, year, student, charge, account.id(), terms.feeName(), amount.setScale(2), CURRENCY, method,
				Status.PENDING, null, null, null, null, username, now, now, null, null, null);
			payments.insert(payment, now.plus(FIRST_CHECK));
			return payment;
		});
		try {
			var checkout = gateway.open(key(account), new OnlinePaymentGateway.Order(created.id().toString(), amount, CURRENCY, CHANNELS.get(method),
				phone.substring(1), "Frais scolaires", clientUrl + "/payment-return"));
			payments.attachCheckout(created.id(), checkout.reference(), checkout.url());
		} catch (RuntimeException exception) {
			// Le parent n'a pas reçu la page de paiement : il ne peut pas avoir été débité.
			logger.warn("Online payment {} could not be opened, cause={}", created.id(), exception.getClass().getSimpleName());
			payments.close(created.id(), Status.FAILED, "NOT_OPENED", null, clock.instant());
			throw new OnlinePaymentException(Reason.PROVIDER_UNAVAILABLE);
		}
		return payments.find(created.id()).orElseThrow();
	}

	/** Relit l'état chez le prestataire si le paiement est en cours. */
	public Optional<OnlinePayment> refresh(UUID school, UUID student, UUID id) {
		return findOwn(school, student, id).map(payment -> {
			if (payment.status() == Status.PENDING && !payment.checkedAt().plus(PARENT_PAUSE).isAfter(clock.instant())) {
				check(payment);
			}
			return payments.find(id).orElseThrow();
		});
	}

	public Optional<OnlinePayment> cancel(UUID school, UUID student, UUID id) {
		return findOwn(school, student, id).map(payment -> {
			if (payment.status() == Status.PENDING && payment.providerReference() != null) {
				try {
					gateway.cancel(key(payments.findAccount(payment.accountId()).orElseThrow()), payment.providerReference());
				} catch (RuntimeException exception) {
					// Déjà débité ou en cours : l'état relu ci-dessous fait foi.
					logger.info("Online payment {} not canceled, cause={}", id, exception.getClass().getSimpleName());
				}
				check(payment);
			}
			return payments.find(id).orElseThrow();
		});
	}

	private Optional<OnlinePayment> findOwn(UUID school, UUID student, UUID id) {
		return payments.find(id).filter(payment -> payment.establishmentId().equals(school) && payment.studentId().equals(student));
	}

	// --- Vérification ---

	@Scheduled(fixedDelayString = "${app.online-payments.interval:PT15S}", initialDelayString = "${app.online-payments.interval:PT15S}")
	public void checkDue() { payments.findDue(clock.instant(), LIST).forEach(this::check); }

	private void check(OnlinePayment payment) {
		Instant now = clock.instant();
		// Vérifications de plus en plus espacées, sans terme : un débit tardif n'est jamais oublié.
		var pause = Duration.between(payment.createdAt(), now).dividedBy(10);
		if (!payments.claim(payment, now, now.plus(pause.compareTo(FIRST_CHECK) < 0 ? FIRST_CHECK : pause))) {
			return;
		}
		if (payment.providerReference() == null) {
			// Arrêt du serveur pendant l'ouverture : le parent n'a jamais reçu la page.
			if (payment.createdAt().plus(Duration.ofMinutes(5)).isBefore(now)) {
				close(payment.id(), Status.FAILED, "NOT_OPENED");
			}
			return;
		}
		try {
			var found = gateway.find(key(payments.findAccount(payment.accountId()).orElseThrow()), payment.providerReference());
			if (found.state() == State.COMPLETE) {
				boolean matches = found.amount() != null && found.amount().compareTo(payment.amount()) == 0 && payment.currency().equals(found.currency())
					&& (found.orderId() == null || found.orderId().equals(payment.id().toString()));
				if (matches) {
					record(payment.id(), Status.PENDING);
				} else {
					close(payment.id(), Status.TO_REVIEW, "AMOUNT_MISMATCH");
				}
			} else if (found.state() != State.PENDING) {
				close(payment.id(), Status.valueOf(found.state().name()), null);
			}
		} catch (RuntimeException exception) {
			logger.warn("Online payment {} not checked, cause={}", payment.id(), exception.getClass().getSimpleName());
		}
	}

	/** Le verrou et l'état attendu garantissent un seul versement, même si deux vérifications aboutissent ensemble. */
	private void record(UUID id, Status expected) {
		try {
			transaction.executeWithoutResult(status -> {
				var payment = payments.lock(id).orElseThrow();
				if (payment.status() != expected) {
					return;
				}
				var recorded = recorder.record(payment.establishmentId(), payment.studentId(), payment.chargeId(), payment.amount(), payment.methodCode(),
					payment.providerReference(), ACTOR);
				payments.close(id, Status.RECORDED, null, recorded.payment().id(), clock.instant());
			});
		} catch (PaymentRuleException exception) {
			review(id, expected, exception.code());
		} catch (PaymentOrderBlockedException exception) {
			review(id, expected, "PAYMENT_ORDER_BLOCKED");
		} catch (TuitionConflictException exception) {
			review(id, expected, "BALANCE_EXCEEDED");
		} catch (TuitionNotFoundException | TuitionValidationException exception) {
			review(id, expected, "FEE_UNAVAILABLE");
		}
	}

	private void review(UUID id, Status expected, String issue) {
		transaction.executeWithoutResult(status -> payments.lock(id).filter(payment -> payment.status() == expected)
			.ifPresent(payment -> payments.close(id, Status.TO_REVIEW, issue, null, clock.instant())));
	}

	private void close(UUID id, Status target, String issue) {
		transaction.executeWithoutResult(status -> payments.lock(id).filter(payment -> payment.status() == Status.PENDING)
			.ifPresent(payment -> payments.close(id, target, issue, null, clock.instant())));
	}

	private boolean open(UUID school) {
		return cipher.available() && licenses.canUseModule(school, SchoolModule.TUITION, clock.instant()) && payments.findActiveAccount(school).isPresent();
	}

	private String key(Account account) { return cipher.decrypt(account.encryptedKey(), account.id()); }

	private boolean accepts(String key) {
		try {
			return gateway.accepts(key);
		} catch (RuntimeException exception) {
			throw new OnlinePaymentException(Reason.PROVIDER_UNAVAILABLE);
		}
	}
}
