package com.galactique.gestionecole.tuition.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import java.util.List;
import com.galactique.gestionecole.tuition.domain.PaymentPlanTerms;

public record CreateTuitionFeeCommand(String name, BigDecimal amount, String currency,
	LocalDate dueDate, UUID feeTypeId, UUID schoolClassId, UUID studentId, List<UUID> schoolClassIds,
    PaymentPlanTerms paymentTerms, String description, String deferralApprovalReason) {
    public CreateTuitionFeeCommand(String name, BigDecimal amount, String currency, LocalDate dueDate,
        UUID feeTypeId, UUID schoolClassId, UUID studentId, List<UUID> schoolClassIds) {
        this(name, amount, currency, dueDate, feeTypeId, schoolClassId, studentId, schoolClassIds, null, null, null);
    }
    public CreateTuitionFeeCommand(String name, BigDecimal amount, String currency, LocalDate dueDate,
        UUID feeTypeId, UUID schoolClassId, UUID studentId, List<UUID> schoolClassIds,
        PaymentPlanTerms paymentTerms, String description) {
        this(name, amount, currency, dueDate, feeTypeId, schoolClassId, studentId, schoolClassIds, paymentTerms, description, null);
    }
}
