package com.galactique.gestionecole.subscriptions.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Abonnement d'une école au logiciel.
 *
 * @param manuallySuspended suspension décidée par un opérateur, qu'un paiement ne lève pas
 * @param accessOpened l'abonnement a déjà donné accès au logiciel
 * @param licenseId licence pilotée par l'abonnement, nulle avant la première ouverture
 * @param licenseOpen dernière décision appliquée à cette licence
 */
public record Subscription(UUID id, long order, UUID establishmentId, String establishmentName, UUID offerId,
	String offerCode, String offerName, SubscriptionStatus status, BigDecimal price, String currency,
	BillingPeriod billingPeriod, LocalDate startsOn, LocalDate trialEndsOn, int graceDays, int paymentTermDays,
	Integer maxActiveStudents, Integer maxStaff, Integer maxCampuses, boolean manuallySuspended, boolean accessOpened,
	Long licenseId, boolean licenseOpen, String createdBy, Instant createdAt) {

	/** La première période payante commence à la fin de l'essai. */
	public LocalDate firstPeriodStart() {
		return trialEndsOn == null ? startsOn : trialEndsOn;
	}

	/** Calculé depuis l'origine : un abonnement du 31 revient au 31 après un mois plus court. */
	public LocalDate periodStart(int index) {
		return firstPeriodStart().plusMonths((long) index * billingPeriod.months());
	}

	public LocalDate periodEnd(int index) {
		return periodStart(index + 1).minusDays(1);
	}
}
