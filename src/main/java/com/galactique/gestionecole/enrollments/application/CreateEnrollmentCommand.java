package com.galactique.gestionecole.enrollments.application;

import java.util.List;
import java.util.UUID;

public record CreateEnrollmentCommand(UUID studentId, UUID schoolClassId, UUID classroomId,
	List<EnrollmentFinancialSelection> financialSelections) {
	public CreateEnrollmentCommand {
		financialSelections = financialSelections == null ? List.of() : List.copyOf(financialSelections);
	}
}
