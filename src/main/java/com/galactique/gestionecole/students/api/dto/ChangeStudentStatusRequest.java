package com.galactique.gestionecole.students.api.dto;

import java.time.LocalDate;

import com.galactique.gestionecole.students.application.ChangeStudentStatusCommand;
import com.galactique.gestionecole.students.domain.StudentStatus;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ChangeStudentStatusRequest(@NotNull StudentStatus status, @Size(max = 500) String reason,
	LocalDate effectiveDate, @Size(max = 200) String destinationSchool) {
	public ChangeStudentStatusCommand toCommand() {
		return new ChangeStudentStatusCommand(status, reason, effectiveDate, destinationSchool);
	}
}
