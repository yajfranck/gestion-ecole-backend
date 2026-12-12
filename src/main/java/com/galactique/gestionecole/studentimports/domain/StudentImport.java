package com.galactique.gestionecole.studentimports.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** {@code withoutClassroomCount} compte les élèves importés à affecter ensuite à une salle. */
public record StudentImport(UUID id, UUID establishmentId, UUID academicYearId, StudentImportStatus status,
	int totalRows, int importedCount, int withoutClassroomCount, int invitationCount, int failedInvitationCount, StudentImportFailure failure,
	String requestedBy, Instant createdAt, Instant startedAt, Instant finishedAt, List<StudentImportError> errors) {
	public StudentImport {
		errors = List.copyOf(errors);
	}
}
