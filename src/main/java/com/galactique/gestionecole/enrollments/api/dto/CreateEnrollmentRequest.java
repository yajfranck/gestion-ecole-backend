package com.galactique.gestionecole.enrollments.api.dto;

import java.util.UUID;
import java.util.List;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

import jakarta.validation.constraints.NotNull;

/** @param payments conservé pour refuser explicitement un client qui croirait encore encaisser à l'inscription */
public record CreateEnrollmentRequest(@NotNull UUID studentId, @NotNull UUID schoolClassId, UUID classroomId,
	List<Object> payments,
	@Size(max = 100) List<@NotNull @Valid EnrollmentFinancialSelectionRequest> financialSelections) {
	public boolean requiresFinancialOverride() {
		return financialSelections != null && financialSelections.stream().anyMatch(EnrollmentFinancialSelectionRequest::requiresOverride);
	}
}
