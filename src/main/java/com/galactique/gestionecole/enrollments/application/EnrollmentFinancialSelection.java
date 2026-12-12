package com.galactique.gestionecole.enrollments.application;

import java.math.BigDecimal;
import java.util.UUID;

public record EnrollmentFinancialSelection(UUID feeId, UUID paymentPlanId, BigDecimal discountAmount,
    boolean approveDeferral, boolean overrideMinimum, String reason, boolean applyProposedDiscount) {
    public EnrollmentFinancialSelection(UUID feeId, UUID paymentPlanId, BigDecimal discountAmount,
        boolean approveDeferral, boolean overrideMinimum, String reason) {
        this(feeId, paymentPlanId, discountAmount, approveDeferral, overrideMinimum, reason, false);
    }
    /** La remise prévue par le modèle n'est pas une dérogation ; celle saisie librement en est une. */
    public boolean requiresOverride() {
        return approveDeferral || overrideMinimum || discountAmount != null && discountAmount.signum() != 0;
    }
}
