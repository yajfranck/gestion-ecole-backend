package com.galactique.gestionecole.subscriptions.application;

import java.math.BigDecimal;
import java.time.LocalDate;

import com.galactique.gestionecole.subscriptions.domain.SaasPaymentMethod;

public record RecordSaasPaymentCommand(BigDecimal amount, SaasPaymentMethod method, String reference, LocalDate paidOn) {
}
