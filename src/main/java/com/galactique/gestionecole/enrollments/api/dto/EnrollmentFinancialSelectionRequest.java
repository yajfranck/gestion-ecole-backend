package com.galactique.gestionecole.enrollments.api.dto;

import java.math.BigDecimal;
import java.util.UUID;
import jakarta.validation.constraints.*;
import com.galactique.gestionecole.enrollments.application.EnrollmentFinancialSelection;

public record EnrollmentFinancialSelectionRequest(@NotNull UUID feeId, UUID paymentPlanId,
    @DecimalMin("0") @Digits(integer=10,fraction=2) BigDecimal discountAmount,
    Boolean approveDeferral, Boolean overrideMinimum, @Size(max=1000) String reason) {
    public EnrollmentFinancialSelection toCommand() {
        return new EnrollmentFinancialSelection(feeId,paymentPlanId,discountAmount,Boolean.TRUE.equals(approveDeferral),Boolean.TRUE.equals(overrideMinimum),reason);
    }
    public boolean requiresOverride() { return toCommand().requiresOverride(); }
}
