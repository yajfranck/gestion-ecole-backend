package com.galactique.gestionecole.subscriptions.domain;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * État attendu d'un abonnement à une date donnée, déduit de ses factures. La même entrée donne toujours le même
 * résultat : rejouer une transition ne change rien.
 */
public final class SubscriptionLifecycle {
	private SubscriptionLifecycle() {
	}

	public static SubscriptionStatus statusOn(Subscription subscription, List<SaasInvoice> invoices, LocalDate today) {
		List<SaasInvoice> paid = invoices.stream().filter(SaasInvoice::paid).toList();
		List<SaasInvoice> unpaid = invoices.stream().filter(SaasInvoice::unpaid).toList();
		boolean covered = paid.stream().anyMatch(invoice -> !invoice.periodEnd().isBefore(today));
		if (subscription.status() == SubscriptionStatus.CANCELLED) {
			return SubscriptionStatus.CANCELLED;
		}
		if (subscription.status() == SubscriptionStatus.EXPIRED) {
			// Émettre une facture après l'expiration ne rouvre rien : seul son règlement le fait.
			return unpaid.isEmpty() && covered ? SubscriptionStatus.ACTIVE : SubscriptionStatus.EXPIRED;
		}
		if (subscription.manuallySuspended()) {
			return SubscriptionStatus.SUSPENDED;
		}
		if (unpaid.stream().anyMatch(invoice -> today.isAfter(invoice.dueOn().plusDays(subscription.graceDays())))) {
			return SubscriptionStatus.SUSPENDED;
		}
		if (unpaid.stream().anyMatch(invoice -> today.isAfter(invoice.dueOn()))) {
			return SubscriptionStatus.PAST_DUE;
		}
		if (!paid.isEmpty()) {
			return covered || !unpaid.isEmpty() ? SubscriptionStatus.ACTIVE : SubscriptionStatus.EXPIRED;
		}
		return subscription.trialEndsOn() != null && today.isBefore(subscription.trialEndsOn())
			? SubscriptionStatus.TRIAL : SubscriptionStatus.PENDING_PAYMENT;
	}

	/** La licence reste ouverte en lecture seule, pour que l'école récupère ses données. */
	public static boolean licenseExpected(Subscription subscription, SubscriptionStatus status, LocalDate today) {
		return switch (status) {
			case TRIAL, ACTIVE -> subscription.accessOpened() || !today.isBefore(subscription.startsOn());
			case PENDING_PAYMENT -> subscription.trialEndsOn() != null && subscription.accessOpened();
			case PAST_DUE, SUSPENDED, CANCELLED, EXPIRED -> subscription.accessOpened();
		};
	}

	/** Après un abonnement terminé, l'école reste en lecture seule jusqu'à l'ouverture du suivant. */
	public static boolean readOnly(Subscription subscription, SubscriptionStatus status, boolean replacesAnother) {
		return status.readOnly() || replacesAnother && !subscription.accessOpened();
	}

	/** Période payée en cours, ou à défaut la dernière commencée. */
	public static Optional<SaasInvoice> currentPeriod(List<SaasInvoice> invoices, LocalDate today) {
		List<SaasInvoice> paid = invoices.stream().filter(SaasInvoice::paid)
			.sorted(Comparator.comparing(SaasInvoice::periodStart)).toList();
		return paid.stream().filter(invoice -> !invoice.periodStart().isAfter(today))
			.reduce((first, second) -> second).or(() -> paid.stream().findFirst());
	}
}
