package com.galactique.gestionecole.enrollments.api.dto;

import java.util.UUID;
import java.util.List;
import com.galactique.gestionecole.students.api.dto.CreateStudentRequest;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Size;

import jakarta.validation.constraints.NotNull;

/**
 * @param studentId élève déjà enregistré ; absent avec {@code newStudent}
 * @param newStudent élève à créer dans la même transaction que son inscription
 * @param payments conservé pour refuser explicitement un client qui croirait encore encaisser à l'inscription
 */
public record CreateEnrollmentRequest(UUID studentId, @Valid CreateStudentRequest newStudent, @NotNull UUID schoolClassId, UUID classroomId,
	List<Object> payments,
	@Size(max = 100) List<@NotNull @Valid EnrollmentFinancialSelectionRequest> financialSelections) {
	@AssertTrue(message = "Provide either studentId or newStudent")
	public boolean isStudentProvidedOnce() {
		return (studentId == null) != (newStudent == null);
	}

	public boolean requiresFinancialOverride() {
		return financialSelections != null && financialSelections.stream().anyMatch(EnrollmentFinancialSelectionRequest::requiresOverride);
	}
}
