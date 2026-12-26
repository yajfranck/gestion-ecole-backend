package com.galactique.gestionecole.subscriptions.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import com.galactique.gestionecole.subscriptions.application.SubscriptionDetails;
import com.galactique.gestionecole.subscriptions.domain.BillingPeriod;
import com.galactique.gestionecole.subscriptions.domain.SubscriptionStatus;
import com.galactique.gestionecole.subscriptions.domain.SubscriptionUsage;

public record SubscriptionResponse(UUID id, UUID establishmentId, String establishmentName, UUID offerId, String offerCode,
	String offerName, SubscriptionStatus status, BigDecimal price, String currency, BillingPeriod billingPeriod,
	LocalDate startsOn, LocalDate trialEndsOn, LocalDate currentPeriodStart, LocalDate currentPeriodEnd, int graceDays,
	int paymentTermDays, Integer maxActiveStudents, Integer maxStaff, Integer maxCampuses, SubscriptionUsage usage,
	BigDecimal balanceDue, String createdBy, Instant createdAt) {
	public static SubscriptionResponse from(SubscriptionDetails details) {
		var item = details.subscription();
		return new SubscriptionResponse(item.id(), item.establishmentId(), item.establishmentName(), item.offerId(),
			item.offerCode(), item.offerName(), item.status(), item.price(), item.currency(), item.billingPeriod(),
			item.startsOn(), item.trialEndsOn(), details.currentPeriodStart(), details.currentPeriodEnd(), item.graceDays(),
			item.paymentTermDays(), item.maxActiveStudents(), item.maxStaff(), item.maxCampuses(), details.usage(),
			details.balanceDue(), item.createdBy(), item.createdAt());
	}
}
