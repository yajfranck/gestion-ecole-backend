package com.galactique.gestionecole.students.api.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import com.galactique.gestionecole.students.domain.StudentStatus;
import com.galactique.gestionecole.students.domain.StudentStatusChange;

public record StudentStatusChangeResponse(UUID id, StudentStatus fromStatus, StudentStatus toStatus, String reason,
	LocalDate effectiveDate, String destinationSchool, String changedBy, Instant changedAt) {
	public static StudentStatusChangeResponse from(StudentStatusChange change) {
		return new StudentStatusChangeResponse(change.id(), change.fromStatus(), change.toStatus(), change.reason(),
			change.effectiveDate(), change.destinationSchool(), change.changedBy(), change.changedAt());
	}
}
