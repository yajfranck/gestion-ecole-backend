package com.galactique.gestionecole.subscriptions.api.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import com.galactique.gestionecole.subscriptions.application.CreateSubscriptionCommand;
import com.galactique.gestionecole.subscriptions.domain.BillingPeriod;

/** Les quotas absents sont illimités. */
public record CreateSubscriptionRequest(@NotNull UUID offerId, @NotNull @Positive BigDecimal price,
	@NotNull @Pattern(regexp = "[A-Za-z]{3}") String currency, @NotNull BillingPeriod billingPeriod,
	@NotNull LocalDate startsOn, LocalDate trialEndsOn, @NotNull @PositiveOrZero @Max(365) Integer graceDays,
	@NotNull @PositiveOrZero @Max(365) Integer paymentTermDays, @PositiveOrZero Integer maxActiveStudents,
	@PositiveOrZero Integer maxStaff, @PositiveOrZero Integer maxCampuses) {
	public CreateSubscriptionCommand toCommand() {
		return new CreateSubscriptionCommand(offerId, price, currency, billingPeriod, startsOn, trialEndsOn, graceDays,
			paymentTermDays, maxActiveStudents, maxStaff, maxCampuses);
	}
}
