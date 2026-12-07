package com.galactique.gestionecole.enrollments.application;

import java.math.BigDecimal;
import java.util.UUID;

public record EnrollmentFinancialSelection(UUID feeId, UUID paymentPlanId, BigDecimal discountAmount,
    boolean approveDeferral, boolean overrideMinimum, String reason) {
    public boolean requiresOverride() {
        return approveDeferral || overrideMinimum || discountAmount != null && discountAmount.signum() != 0;
    }
}
