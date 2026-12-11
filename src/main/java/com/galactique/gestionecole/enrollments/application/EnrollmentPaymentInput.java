package com.galactique.gestionecole.enrollments.application;

import java.math.BigDecimal;
import java.util.UUID;

public record EnrollmentPaymentInput(UUID feeId, BigDecimal amount, String paymentMethodCode, String reference, String description) {
    public EnrollmentPaymentInput(UUID feeId,BigDecimal amount,String method,String reference) { this(feeId,amount,method,reference,null); }
}
