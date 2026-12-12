package com.galactique.gestionecole.studentimports.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record StudentImport(UUID id, UUID establishmentId, UUID academicYearId, StudentImportStatus status,
	int totalRows, int importedCount, int invitationCount, int failedInvitationCount, StudentImportFailure failure,
	String requestedBy, Instant createdAt, Instant startedAt, Instant finishedAt, List<StudentImportError> errors) {
	public StudentImport {
		errors = List.copyOf(errors);
	}
}
