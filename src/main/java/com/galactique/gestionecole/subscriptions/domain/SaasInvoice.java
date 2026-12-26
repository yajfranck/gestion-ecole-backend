package com.galactique.gestionecole.subscriptions.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record SaasInvoice(UUID id, String number, UUID subscriptionId, int periodIndex, LocalDate periodStart,
	LocalDate periodEnd, BigDecimal amount, String currency, LocalDate issuedOn, LocalDate dueOn, Instant cancelledAt,
	List<SaasPayment> payments) {
	public SaasInvoice {
		payments = List.copyOf(payments);
	}

	public BigDecimal paidAmount() {
		return payments.stream().filter(SaasPayment::effective).map(SaasPayment::amount)
			.reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
	}

	/** Reste à payer ; une facture annulée ne réclame plus rien. */
	public BigDecimal balance() {
		return cancelled() ? BigDecimal.ZERO.setScale(2) : amount.subtract(paidAmount());
	}

	public boolean cancelled() {
		return cancelledAt != null;
	}

	public boolean paid() {
		return !cancelled() && balance().signum() == 0;
	}

	public boolean unpaid() {
		return !cancelled() && balance().signum() > 0;
	}

	public SaasInvoiceStatus status() {
		if (cancelled()) {
			return SaasInvoiceStatus.CANCELLED;
		}
		if (paid()) {
			return SaasInvoiceStatus.PAID;
		}
		return paidAmount().signum() > 0 ? SaasInvoiceStatus.PARTIALLY_PAID : SaasInvoiceStatus.ISSUED;
	}
}
