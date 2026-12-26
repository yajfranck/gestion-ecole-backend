package com.galactique.gestionecole.subscriptions.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.licenses.domain.LicenseRepository;
import com.galactique.gestionecole.licenses.domain.LicenseState;
import com.galactique.gestionecole.licenses.domain.PlatformLicense;
import com.galactique.gestionecole.subscriptions.domain.SaasInvoice;
import com.galactique.gestionecole.subscriptions.domain.Subscription;
import com.galactique.gestionecole.subscriptions.domain.SubscriptionEvent;
import com.galactique.gestionecole.subscriptions.domain.SubscriptionLifecycle;
import com.galactique.gestionecole.subscriptions.domain.SubscriptionRepository;
import com.galactique.gestionecole.subscriptions.domain.SubscriptionStatus;

/**
 * Applique l'état attendu d'un abonnement et la licence correspondante. Seul le changement d'une décision agit sur
 * la licence : une intervention manuelle de l'administrateur plateforme n'est pas défaite à chaque passage.
 */
@Service
public class SubscriptionStateService {
	public static final String SYSTEM_ACTOR = "SYSTEM";

	private final SubscriptionRepository subscriptions;
	private final LicenseApplicationService licenses;
	private final LicenseRepository licenseRepository;
	private final SubscriptionCalendar calendar;

	public SubscriptionStateService(SubscriptionRepository subscriptions, LicenseApplicationService licenses,
		LicenseRepository licenseRepository, SubscriptionCalendar calendar) {
		this.subscriptions = subscriptions;
		this.licenses = licenses;
		this.licenseRepository = licenseRepository;
		this.calendar = calendar;
	}

	/** Transitions dues à la date du jour ; sans effet si elles sont déjà appliquées. */
	@Transactional
	public Subscription refresh(UUID subscriptionId) {
		Subscription locked = subscriptions.findForUpdate(subscriptionId).orElseThrow(SubscriptionNotFoundException::new);
		return apply(locked, SYSTEM_ACTOR);
	}

	/** {@code subscription} est déjà verrouillé par l'appelant. */
	Subscription apply(Subscription subscription, String actor) {
		boolean latest = subscriptions.findLatest(subscription.establishmentId())
			.filter(item -> item.id().equals(subscription.id())).isPresent();
		if (!latest) {
			// Un ancien abonnement peut encore être soldé, sans plus agir sur l'accès de l'école.
			return subscription;
		}
		List<SaasInvoice> invoices = subscriptions.findInvoices(subscription.id());
		LocalDate today = calendar.today();
		SubscriptionStatus status = SubscriptionLifecycle.statusOn(subscription, invoices, today);
		Subscription updated = subscription;
		if (status != subscription.status()) {
			updated = with(subscription, status, subscription.accessOpened(), subscription.licenseId(), subscription.licenseOpen());
			record(updated, "STATUS_CHANGED", subscription.status(), status, actor, null);
		}
		boolean expected = SubscriptionLifecycle.licenseExpected(updated, status, today);
		if (expected != updated.licenseOpen()) {
			updated = expected ? openLicense(updated, actor) : closeLicense(updated, actor);
		}
		if (!updated.equals(subscription)) {
			subscriptions.updateState(updated, calendar.now());
		}
		return updated;
	}

	void record(Subscription subscription, String action, SubscriptionStatus from, SubscriptionStatus to, String actor,
		String details) {
		subscriptions.insertEvent(new SubscriptionEvent(UUID.randomUUID(), subscription.id(), action, from, to, actor,
			details, calendar.now()));
	}

	private Subscription openLicense(Subscription subscription, String actor) {
		// Une licence déjà programmée par la plateforme est respectée : celle de l'abonnement s'arrête à son début.
		Instant until = licenseRepository.findLicenses(subscription.establishmentId()).stream()
			.filter(license -> license.stateAt(Instant.now()) != LicenseState.EXPIRED)
			.map(PlatformLicense::validFrom).filter(start -> start.isAfter(Instant.now()))
			.min(Instant::compareTo).orElse(null);
		PlatformLicense license = licenses.assign(subscription.establishmentId(), subscription.offerId(), null, until, actor);
		record(subscription, "LICENSE_OPENED", null, null, actor, "Offer " + subscription.offerCode());
		return with(subscription, subscription.status(), true, license.id(), true);
	}

	private Subscription closeLicense(Subscription subscription, String actor) {
		boolean running = licenseRepository.findLicenses(subscription.establishmentId()).stream()
			.filter(license -> license.id().equals(subscription.licenseId()))
			.anyMatch(license -> license.stateAt(Instant.now()) != LicenseState.EXPIRED);
		if (running) {
			licenses.end(subscription.establishmentId(), subscription.licenseId(), actor);
		}
		record(subscription, "LICENSE_CLOSED", null, null, actor, "Offer " + subscription.offerCode());
		return with(subscription, subscription.status(), subscription.accessOpened(), subscription.licenseId(), false);
	}

	private static Subscription with(Subscription s, SubscriptionStatus status, boolean accessOpened, Long licenseId,
		boolean licenseOpen) {
		return copy(s, status, s.manuallySuspended(), accessOpened, licenseId, licenseOpen);
	}

	static Subscription withManualSuspension(Subscription s, boolean suspended) {
		return copy(s, s.status(), suspended, s.accessOpened(), s.licenseId(), s.licenseOpen());
	}

	static Subscription withStatus(Subscription s, SubscriptionStatus status) {
		return with(s, status, s.accessOpened(), s.licenseId(), s.licenseOpen());
	}

	private static Subscription copy(Subscription s, SubscriptionStatus status, boolean manuallySuspended,
		boolean accessOpened, Long licenseId, boolean licenseOpen) {
		return new Subscription(s.id(), s.order(), s.establishmentId(), s.establishmentName(), s.offerId(), s.offerCode(),
			s.offerName(), status, s.price(), s.currency(), s.billingPeriod(), s.startsOn(), s.trialEndsOn(), s.graceDays(),
			s.paymentTermDays(), s.maxActiveStudents(), s.maxStaff(), s.maxCampuses(), manuallySuspended, accessOpened,
			licenseId, licenseOpen, s.createdBy(), s.createdAt());
	}
}
