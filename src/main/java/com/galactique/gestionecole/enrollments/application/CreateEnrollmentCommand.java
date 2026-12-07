package com.galactique.gestionecole.enrollments.application;

import java.util.UUID;
import java.util.List;

public record CreateEnrollmentCommand(UUID studentId, UUID schoolClassId, UUID classroomId,
	boolean acceptAdvance, List<EnrollmentPaymentInput> payments, List<EnrollmentFinancialSelection> financialSelections) {
	public CreateEnrollmentCommand {
        payments = payments == null ? List.of() : List.copyOf(payments);
        financialSelections = financialSelections == null ? List.of() : List.copyOf(financialSelections);
    }
    public CreateEnrollmentCommand(UUID studentId, UUID schoolClassId, UUID classroomId,
        boolean acceptAdvance, List<EnrollmentPaymentInput> payments) {
        this(studentId,schoolClassId,classroomId,acceptAdvance,payments,List.of());
    }
}
