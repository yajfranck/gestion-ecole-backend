package com.galactique.gestionecole.guardians.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.galactique.gestionecole.tuition.application.TuitionApplicationService.PaymentEntry;

public record GuardianPaymentResponse(UUID id, String receiptNumber, BigDecimal amount, String currency,
	String paymentMethodName, String reference, Instant receivedAt, String description, BigDecimal reversedAmount) {
	public static GuardianPaymentResponse from(PaymentEntry entry) {
		var payment = entry.payment();
		return new GuardianPaymentResponse(payment.id(), payment.receiptNumber(), payment.amount(),
			payment.currency(), payment.paymentMethodName(), payment.reference(), payment.receivedAt(), payment.description(), entry.reversedAmount());
	}
}
