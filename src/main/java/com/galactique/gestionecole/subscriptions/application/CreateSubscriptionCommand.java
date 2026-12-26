package com.galactique.gestionecole.subscriptions.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import com.galactique.gestionecole.subscriptions.domain.BillingPeriod;

public record CreateSubscriptionCommand(UUID offerId, BigDecimal price, String currency, BillingPeriod billingPeriod,
	LocalDate startsOn, LocalDate trialEndsOn, int graceDays, int paymentTermDays, Integer maxActiveStudents,
	Integer maxStaff, Integer maxCampuses) {
}
