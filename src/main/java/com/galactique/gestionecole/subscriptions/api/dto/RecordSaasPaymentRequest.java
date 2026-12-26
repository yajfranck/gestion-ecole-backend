package com.galactique.gestionecole.subscriptions.api.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import com.galactique.gestionecole.subscriptions.application.RecordSaasPaymentCommand;
import com.galactique.gestionecole.subscriptions.domain.SaasPaymentMethod;

public record RecordSaasPaymentRequest(@NotNull @Positive BigDecimal amount, @NotNull SaasPaymentMethod method,
	@Size(max = 100) String reference, @NotNull LocalDate paidOn) {
	public RecordSaasPaymentCommand toCommand() {
		return new RecordSaasPaymentCommand(amount, method, reference, paidOn);
	}
}
