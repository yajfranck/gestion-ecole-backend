package com.galactique.gestionecole.subscriptions.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.galactique.gestionecole.subscriptions.domain.SaasInvoice;
import com.galactique.gestionecole.subscriptions.domain.SaasInvoiceStatus;
import com.galactique.gestionecole.subscriptions.domain.SaasPayment;
import com.galactique.gestionecole.subscriptions.domain.SaasPaymentMethod;

public record SaasInvoiceResponse(UUID id, String number, UUID subscriptionId, LocalDate periodStart, LocalDate periodEnd,
	BigDecimal amount, String currency, LocalDate issuedOn, LocalDate dueOn, BigDecimal paidAmount, BigDecimal balance,
	SaasInvoiceStatus status, List<SaasPaymentResponse> payments) {
	public record SaasPaymentResponse(UUID id, BigDecimal amount, SaasPaymentMethod method, String reference,
		LocalDate paidOn, String recordedBy, Instant recordedAt, Instant reversedAt, String reversalReason) {
		static SaasPaymentResponse from(SaasPayment payment) {
			return new SaasPaymentResponse(payment.id(), payment.amount(), payment.method(), payment.reference(),
				payment.paidOn(), payment.recordedBy(), payment.recordedAt(), payment.reversedAt(), payment.reversalReason());
		}
	}

	public static SaasInvoiceResponse from(SaasInvoice invoice) {
		return new SaasInvoiceResponse(invoice.id(), invoice.number(), invoice.subscriptionId(), invoice.periodStart(),
			invoice.periodEnd(), invoice.amount(), invoice.currency(), invoice.issuedOn(), invoice.dueOn(),
			invoice.paidAmount(), invoice.balance(), invoice.status(),
			invoice.payments().stream().map(SaasPaymentResponse::from).toList());
	}
}
