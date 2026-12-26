package com.galactique.gestionecole.students.application;

import java.time.LocalDate;

import com.galactique.gestionecole.students.domain.StudentStatus;

public record ChangeStudentStatusCommand(StudentStatus status, String reason, LocalDate effectiveDate,
	String destinationSchool) {
}
