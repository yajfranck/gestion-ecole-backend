package com.galactique.gestionecole.subscriptions.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Paiement manuel ; une annulation s'ajoute à côté sans modifier les données d'origine. */
public record SaasPayment(UUID id, UUID invoiceId, BigDecimal amount, SaasPaymentMethod method, String reference,
	LocalDate paidOn, String recordedBy, Instant recordedAt, Instant reversedAt, String reversalReason) {
	public boolean effective() {
		return reversedAt == null;
	}
}
