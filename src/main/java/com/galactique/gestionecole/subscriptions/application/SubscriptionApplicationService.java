package com.galactique.gestionecole.subscriptions.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.IntStream;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.establishments.application.EstablishmentApplicationService;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.security.application.CallerScopeService;
import com.galactique.gestionecole.shared.DisplayMoney;
import com.galactique.gestionecole.subscriptions.domain.SaasInvoice;
import com.galactique.gestionecole.subscriptions.domain.SaasPayment;
import com.galactique.gestionecole.subscriptions.domain.Subscription;
import com.galactique.gestionecole.subscriptions.domain.SubscriptionEvent;
import com.galactique.gestionecole.subscriptions.domain.SubscriptionLifecycle;
import com.galactique.gestionecole.subscriptions.domain.SubscriptionPage;
import com.galactique.gestionecole.subscriptions.domain.SubscriptionRepository;
import com.galactique.gestionecole.subscriptions.domain.SubscriptionStatus;
import com.galactique.gestionecole.subscriptions.domain.SubscriptionUsage;

/**
 * Abonnements au logiciel suivis manuellement par la plateforme. Chaque écriture verrouille l'abonnement avant
 * l'établissement : cet ordre est commun aux quotas et aux transitions planifiées.
 */
@Service
public class SubscriptionApplicationService {
	private static final int MAX_PAGE_SIZE = 100;
	private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 100;
	private static final BigDecimal MAX_AMOUNT = new BigDecimal("999999999999.99");

	private final SubscriptionRepository subscriptions;
	private final SubscriptionStateService states;
	private final EstablishmentApplicationService establishments;
	private final LicenseApplicationService licenses;
	private final CallerScopeService callerScope;
	private final SubscriptionCalendar calendar;
	private final int dueSoonDays;

	public SubscriptionApplicationService(SubscriptionRepository subscriptions, SubscriptionStateService states,
		EstablishmentApplicationService establishments, LicenseApplicationService licenses, CallerScopeService callerScope,
		SubscriptionCalendar calendar, @Value("${app.subscriptions.due-soon-days:7}") int dueSoonDays) {
		this.subscriptions = subscriptions;
		this.states = states;
		this.establishments = establishments;
		this.licenses = licenses;
		this.callerScope = callerScope;
		this.calendar = calendar;
		this.dueSoonDays = dueSoonDays;
	}

	public record DetailsPage(List<SubscriptionDetails> content, int page, int size, long totalElements) {
	}

	/** @param subscription null pour une école sans abonnement */
	public record EstablishmentSubscription(SubscriptionDetails subscription, List<SaasInvoice> invoices,
		boolean readOnly, boolean dueSoon) {
	}

	@Transactional(readOnly = true)
	public DetailsPage findAll(SubscriptionStatus status, int page, int size, String username) {
		callerScope.requirePlatformScope(username);
		if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
			throw new SubscriptionValidationException("page must be non-negative and size must be between 1 and 100");
		}
		SubscriptionPage found = subscriptions.findPage(status, page, size);
		return new DetailsPage(details(found.content()), page, size, found.totalElements());
	}

	@Transactional(readOnly = true)
	public List<SaasInvoice> findInvoices(UUID subscriptionId, String username) {
		callerScope.requirePlatformScope(username);
		subscriptions.find(subscriptionId).orElseThrow(SubscriptionNotFoundException::new);
		return subscriptions.findInvoices(subscriptionId);
	}

	@Transactional(readOnly = true)
	public List<SubscriptionEvent> findEvents(UUID subscriptionId, String username) {
		callerScope.requirePlatformScope(username);
		subscriptions.find(subscriptionId).orElseThrow(SubscriptionNotFoundException::new);
		return subscriptions.findEvents(subscriptionId);
	}

	@Transactional(readOnly = true)
	public EstablishmentSubscription findForEstablishment(UUID establishmentId, String username) {
		if (!callerScope.hasEstablishmentAccess(username, establishmentId)) {
			throw new AccessDeniedException("Establishment is outside caller scope");
		}
		var latest = subscriptions.findLatest(establishmentId);
		if (latest.isEmpty()) {
			return new EstablishmentSubscription(null, List.of(), false, false);
		}
		List<SaasInvoice> invoices = subscriptions.findInvoices(latest.get().id());
		LocalDate today = calendar.today();
		// État du jour, même si la tâche planifiée n'est pas encore passée.
		Subscription current = SubscriptionStateService.withStatus(latest.get(),
			SubscriptionLifecycle.statusOn(latest.get(), invoices, today));
		boolean dueSoon = invoices.stream().filter(SaasInvoice::unpaid).map(SaasInvoice::dueOn)
			.anyMatch(due -> !due.isBefore(today) && !due.isAfter(today.plusDays(dueSoonDays)));
		return new EstablishmentSubscription(details(List.of(current)).getFirst(), invoices,
			SubscriptionLifecycle.readOnly(current, current.status(), subscriptions.hasEarlier(current)), dueSoon);
	}

	@Transactional
	public SubscriptionDetails create(UUID establishmentId, CreateSubscriptionCommand command, String username) {
		callerScope.requirePlatformScope(username);
		String currency = validate(command);
		var previous = subscriptions.findLatest(establishmentId)
			.flatMap(item -> subscriptions.findForUpdate(item.id())).map(item -> states.apply(item, username));
		if (!establishments.lockForLicenseManagement(establishmentId).enabled()) {
			throw new SubscriptionNotFoundException();
		}
		// Relu sous le verrou de l'établissement : une création concurrente est désormais visible.
		boolean replaceable = subscriptions.findLatest(establishmentId).map(Subscription::status)
			.map(SubscriptionStatus::terminated).orElse(true);
		if (!replaceable || previous.filter(item -> !item.status().terminated()).isPresent()) {
			throw new SubscriptionConflictException("SUBSCRIPTION_ALREADY_EXISTS",
				"The establishment already has a subscription that is not terminated");
		}
		var offer = licenses.findOffers().stream().filter(item -> item.id().equals(command.offerId())).findFirst()
			.orElseThrow(SubscriptionNotFoundException::new);
		UUID id = UUID.randomUUID();
		subscriptions.insert(new Subscription(id, 0, establishmentId, null, offer.id(), offer.code(), offer.name(),
			command.trialEndsOn() == null ? SubscriptionStatus.PENDING_PAYMENT : SubscriptionStatus.TRIAL,
			command.price().setScale(2), currency, command.billingPeriod(), command.startsOn(), command.trialEndsOn(),
			command.graceDays(), command.paymentTermDays(), command.maxActiveStudents(), command.maxStaff(),
			command.maxCampuses(), false, false, null, false, username, calendar.now()));
		Subscription created = lock(id);
		states.record(created, "CREATED", null, created.status(), username, "Offer " + offer.code());
		issue(created, username);
		return detailsOf(states.apply(created, username));
	}

	@Transactional
	public SubscriptionDetails suspend(UUID subscriptionId, String reason, String username) {
		callerScope.requirePlatformScope(username);
		Subscription current = refreshed(subscriptionId, username);
		if (current.status().terminated() || current.manuallySuspended()) {
			throw stateConflict();
		}
		Subscription suspended = SubscriptionStateService.withManualSuspension(current, true);
		return decide(current, suspended, "SUSPENDED", reason, username);
	}

	/** Lève une suspension décidée par un opérateur ; un impayé ne se lève que par son règlement. */
	@Transactional
	public SubscriptionDetails reactivate(UUID subscriptionId, String reason, String username) {
		callerScope.requirePlatformScope(username);
		Subscription current = refreshed(subscriptionId, username);
		if (current.status() != SubscriptionStatus.SUSPENDED) {
			throw stateConflict();
		}
		Subscription lifted = SubscriptionStateService.withManualSuspension(current, false);
		if (SubscriptionLifecycle.statusOn(lifted, subscriptions.findInvoices(subscriptionId), calendar.today())
			== SubscriptionStatus.SUSPENDED) {
			throw new SubscriptionConflictException("SUBSCRIPTION_PAYMENT_REQUIRED",
				"The overdue invoices must be paid before the subscription can be reactivated");
		}
		return decide(current, lifted, "REACTIVATED", reason, username);
	}

	@Transactional
	public SubscriptionDetails cancel(UUID subscriptionId, String reason, String username) {
		callerScope.requirePlatformScope(username);
		Subscription current = refreshed(subscriptionId, username);
		if (current.status().terminated()) {
			throw stateConflict();
		}
		return decide(current, SubscriptionStateService.withStatus(current, SubscriptionStatus.CANCELLED), "CANCELLED",
			reason, username);
	}

	/** Une limite inférieure à l'usage n'est pas refusée : elle ne bloque que les prochains ajouts. */
	@Transactional
	public SubscriptionDetails updateQuotas(UUID subscriptionId, Integer maxActiveStudents, Integer maxStaff,
		Integer maxCampuses, String username) {
		callerScope.requirePlatformScope(username);
		Subscription current = refreshed(subscriptionId, username);
		if (current.status().terminated()) {
			throw stateConflict();
		}
		subscriptions.updateQuotas(subscriptionId, maxActiveStudents, maxStaff, maxCampuses, calendar.now());
		states.record(current, "QUOTAS_UPDATED", null, null, username,
			"Élèves : " + change(current.maxActiveStudents(), maxActiveStudents)
				+ " ; personnel : " + change(current.maxStaff(), maxStaff)
				+ " ; campus : " + change(current.maxCampuses(), maxCampuses));
		return detailsOf(lock(subscriptionId));
	}

	private static String change(Integer before, Integer after) {
		return limit(before) + " → " + limit(after);
	}

	private static String limit(Integer value) {
		return value == null ? "illimité" : value.toString();
	}

	@Transactional
	public SaasInvoice issueNextInvoice(UUID subscriptionId, String username) {
		callerScope.requirePlatformScope(username);
		Subscription current = refreshed(subscriptionId, username);
		if (current.status() == SubscriptionStatus.CANCELLED || !isLatest(current)) {
			throw stateConflict();
		}
		if (subscriptions.findInvoices(subscriptionId).stream().filter(SaasInvoice::unpaid)
			.anyMatch(invoice -> invoice.periodStart().isAfter(calendar.today()))) {
			throw new SubscriptionConflictException("SUBSCRIPTION_INVOICE_ALREADY_ISSUED",
				"The invoice of the next period is already issued and unpaid");
		}
		SaasInvoice issued = issue(current, username);
		states.apply(current, username);
		return issued;
	}

	@Transactional
	public SaasInvoice cancelInvoice(UUID invoiceId, String reason, String username) {
		callerScope.requirePlatformScope(username);
		Subscription current = lockByInvoice(invoiceId);
		SaasInvoice invoice = invoice(current.id(), invoiceId);
		if (invoice.cancelled()) {
			throw stateConflict();
		}
		if (invoice.paidAmount().signum() > 0) {
			throw new SubscriptionConflictException("SUBSCRIPTION_INVOICE_PAID",
				"An invoice with a payment cannot be cancelled; reverse its payments first");
		}
		subscriptions.cancelInvoice(invoiceId, reason.strip(), username, calendar.now());
		states.record(current, "INVOICE_CANCELLED", null, null, username, invoice.number() + " : " + reason.strip());
		states.apply(current, username);
		return invoice(current.id(), invoiceId);
	}

	/** Rejouer la même demande avec la même clé renvoie la facture sans second paiement. */
	@Transactional
	public SaasInvoice recordPayment(UUID invoiceId, RecordSaasPaymentCommand command, String idempotencyKey, String username) {
		callerScope.requirePlatformScope(username);
		if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
			throw new SubscriptionValidationException("An Idempotency-Key of at most 100 characters is required");
		}
		requireAmount(command.amount(), "amount");
		if (command.paidOn().isAfter(calendar.today())) {
			throw new SubscriptionValidationException("paidOn must not be in the future");
		}
		Subscription current = lockByInvoice(invoiceId);
		SaasInvoice invoice = invoice(current.id(), invoiceId);
		String reference = command.reference() == null || command.reference().isBlank() ? null : command.reference().strip();
		// Avant les contrôles d'état et de solde : le paiement rejoué a déjà réduit le solde.
		var previous = subscriptions.findPaymentByIdempotencyKey(idempotencyKey);
		if (previous.isPresent()) {
			SaasPayment recorded = previous.get();
			if (!recorded.invoiceId().equals(invoiceId) || recorded.amount().compareTo(command.amount()) != 0
				|| recorded.method() != command.method() || !Objects.equals(recorded.reference(), reference)
				|| !recorded.paidOn().equals(command.paidOn())) {
				throw idempotencyKeyReused();
			}
			return invoice;
		}
		if (invoice.cancelled()) {
			throw stateConflict();
		}
		if (command.amount().compareTo(invoice.balance()) > 0) {
			throw new SubscriptionConflictException("SUBSCRIPTION_OVERPAYMENT", "The payment exceeds the invoice balance");
		}
		SaasPayment payment = new SaasPayment(UUID.randomUUID(), invoiceId, command.amount().setScale(2), command.method(),
			reference, command.paidOn(), username, calendar.now(), null, null);
		try {
			subscriptions.insertPayment(payment, idempotencyKey);
		} catch (DuplicateKeyException exception) {
			// Même clé utilisée au même moment sur la facture d'un autre abonnement, donc sous un autre verrou.
			throw idempotencyKeyReused();
		}
		states.record(current, "PAYMENT_RECORDED", null, null, username, amountOf(invoice, payment));
		states.apply(current, username);
		return invoice(current.id(), invoiceId);
	}

	/** Le paiement reste visible avec son annulation, puis l'état de l'abonnement est recalculé. */
	@Transactional
	public SaasInvoice reversePayment(UUID paymentId, String reason, String username) {
		callerScope.requirePlatformScope(username);
		Subscription current = subscriptions.findSubscriptionIdByPayment(paymentId).map(this::lock)
			.orElseThrow(SubscriptionNotFoundException::new);
		SaasInvoice invoice = subscriptions.findInvoices(current.id()).stream()
			.filter(item -> item.payments().stream().anyMatch(payment -> payment.id().equals(paymentId)))
			.findFirst().orElseThrow(SubscriptionNotFoundException::new);
		SaasPayment payment = invoice.payments().stream().filter(item -> item.id().equals(paymentId)).findFirst().orElseThrow();
		if (!payment.effective()) {
			throw stateConflict();
		}
		subscriptions.insertReversal(paymentId, reason.strip(), username, calendar.now());
		states.record(current, "PAYMENT_REVERSED", null, null, username, amountOf(invoice, payment) + " : " + reason.strip());
		states.apply(current, username);
		return invoice(current.id(), invoice.id());
	}

	/** Émet la première période sans facture valable : une facture annulée peut donc être réémise. */
	private SaasInvoice issue(Subscription subscription, String actor) {
		List<Integer> issued = subscriptions.findInvoices(subscription.id()).stream()
			.filter(invoice -> !invoice.cancelled()).map(SaasInvoice::periodIndex).toList();
		int index = IntStream.iterate(0, value -> value + 1).filter(value -> !issued.contains(value)).findFirst().orElseThrow();
		LocalDate today = calendar.today();
		LocalDate start = subscription.periodStart(index);
		LocalDate due = (start.isAfter(today) ? start : today).plusDays(subscription.paymentTermDays());
		String number = String.format(Locale.ROOT, "SAAS-%04d-%06d", today.getYear(),
			subscriptions.nextInvoiceNumber(today.getYear()));
		SaasInvoice invoice = new SaasInvoice(UUID.randomUUID(), number, subscription.id(), index, start,
			subscription.periodEnd(index), subscription.price(), subscription.currency(), today, due, null, List.of());
		subscriptions.insertInvoice(invoice, actor, calendar.now());
		states.record(subscription, "INVOICE_ISSUED", null, null, actor, number);
		return invoice;
	}

	private SubscriptionDetails decide(Subscription current, Subscription decided, String action, String reason, String actor) {
		// La décision est enregistrée une fois avec son motif, puis la licence suit.
		Subscription next = SubscriptionStateService.withStatus(decided,
			SubscriptionLifecycle.statusOn(decided, subscriptions.findInvoices(current.id()), calendar.today()));
		subscriptions.updateState(next, calendar.now());
		states.record(next, action, current.status(), next.status(), actor, reason.strip());
		return detailsOf(states.apply(next, actor));
	}

	private Subscription refreshed(UUID subscriptionId, String actor) {
		return states.apply(lock(subscriptionId), actor);
	}

	private Subscription lock(UUID subscriptionId) {
		return subscriptions.findForUpdate(subscriptionId).orElseThrow(SubscriptionNotFoundException::new);
	}

	private Subscription lockByInvoice(UUID invoiceId) {
		return subscriptions.findSubscriptionIdByInvoice(invoiceId).map(this::lock)
			.orElseThrow(SubscriptionNotFoundException::new);
	}

	private boolean isLatest(Subscription subscription) {
		return subscriptions.findLatest(subscription.establishmentId())
			.filter(item -> item.id().equals(subscription.id())).isPresent();
	}

	private SaasInvoice invoice(UUID subscriptionId, UUID invoiceId) {
		return subscriptions.findInvoices(subscriptionId).stream().filter(item -> item.id().equals(invoiceId))
			.findFirst().orElseThrow(SubscriptionNotFoundException::new);
	}

	private SubscriptionDetails detailsOf(Subscription subscription) {
		return details(List.of(subscription)).getFirst();
	}

	private List<SubscriptionDetails> details(Collection<Subscription> items) {
		LocalDate today = calendar.today();
		Map<UUID, List<SaasInvoice>> invoices = subscriptions.findInvoices(items.stream().map(Subscription::id).toList());
		Map<UUID, SubscriptionUsage> usage = subscriptions.findUsage(
			items.stream().map(Subscription::establishmentId).distinct().toList(), today);
		return items.stream().map(item -> {
			List<SaasInvoice> own = invoices.getOrDefault(item.id(), List.of());
			var period = SubscriptionLifecycle.currentPeriod(own, today);
			return new SubscriptionDetails(item, period.map(SaasInvoice::periodStart).orElse(null),
				period.map(SaasInvoice::periodEnd).orElse(null),
				usage.getOrDefault(item.establishmentId(), SubscriptionUsage.NONE),
				own.stream().map(SaasInvoice::balance).reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add));
		}).toList();
	}

	private static String amountOf(SaasInvoice invoice, SaasPayment payment) {
		return invoice.number() + " : " + DisplayMoney.format(payment.amount(), invoice.currency());
	}

	private static String validate(CreateSubscriptionCommand command) {
		requireAmount(command.price(), "price");
		if (command.trialEndsOn() != null && !command.trialEndsOn().isAfter(command.startsOn())) {
			throw new SubscriptionValidationException("trialEndsOn must be after startsOn");
		}
		String currency = command.currency().strip().toUpperCase(Locale.ROOT);
		try {
			return Currency.getInstance(currency).getCurrencyCode();
		} catch (IllegalArgumentException exception) {
			throw new SubscriptionValidationException("currency must be an ISO 4217 code");
		}
	}

	private static void requireAmount(BigDecimal amount, String field) {
		if (amount == null || amount.signum() <= 0 || amount.compareTo(MAX_AMOUNT) > 0
			|| amount.stripTrailingZeros().scale() > 2) {
			throw new SubscriptionValidationException(field + " must be positive with at most two decimals");
		}
	}

	private static SubscriptionConflictException idempotencyKeyReused() {
		return new SubscriptionConflictException("IDEMPOTENCY_KEY_REUSED",
			"The Idempotency-Key was already used for a different payment");
	}

	private static SubscriptionConflictException stateConflict() {
		return new SubscriptionConflictException("SUBSCRIPTION_STATE_CONFLICT",
			"The operation conflicts with the current subscription or invoice state");
	}
}
