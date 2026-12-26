package com.galactique.gestionecole.subscriptions.application;

import java.math.BigDecimal;
import java.time.LocalDate;

import com.galactique.gestionecole.subscriptions.domain.Subscription;
import com.galactique.gestionecole.subscriptions.domain.SubscriptionUsage;

public record SubscriptionDetails(Subscription subscription, LocalDate currentPeriodStart, LocalDate currentPeriodEnd,
	SubscriptionUsage usage, BigDecimal balanceDue) {
}
