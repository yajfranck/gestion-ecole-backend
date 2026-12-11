package com.galactique.gestionecole.tuition.application;

import com.galactique.gestionecole.tuition.domain.PaymentOrder;

public class PaymentOrderBlockedException extends RuntimeException {
    private final PaymentOrder.Eligibility eligibility;
    public PaymentOrderBlockedException(PaymentOrder.Eligibility eligibility) {
        super("Réglez les frais bloquants précédents avant ce paiement.");
        this.eligibility = eligibility;
    }
    public PaymentOrder.Eligibility eligibility() { return eligibility; }
}
