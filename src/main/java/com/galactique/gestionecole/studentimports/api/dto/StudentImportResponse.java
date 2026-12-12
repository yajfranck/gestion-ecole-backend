package com.galactique.gestionecole.studentimports.api.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.galactique.gestionecole.studentimports.domain.StudentImport;
import com.galactique.gestionecole.studentimports.domain.StudentImportFailure;
import com.galactique.gestionecole.studentimports.domain.StudentImportStatus;

public record StudentImportResponse(UUID id, UUID establishmentId, UUID academicYearId, StudentImportStatus status,
	int totalRows, int importedCount, int withoutClassroomCount, int invitationCount, int failedInvitationCount, StudentImportFailure failureCode,
	String requestedBy, Instant createdAt, Instant startedAt, Instant finishedAt, List<StudentImportErrorResponse> errors) {
	public static StudentImportResponse from(StudentImport item) {
		return new StudentImportResponse(item.id(), item.establishmentId(), item.academicYearId(), item.status(),
			item.totalRows(), item.importedCount(), item.withoutClassroomCount(), item.invitationCount(), item.failedInvitationCount(), item.failure(),
			item.requestedBy(), item.createdAt(), item.startedAt(), item.finishedAt(),
			item.errors().stream().map(StudentImportErrorResponse::from).toList());
	}
}
