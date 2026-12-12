package com.galactique.gestionecole.studentimports.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StudentImportRepository {
	StudentImport create(UUID establishmentId, UUID academicYearId, int totalRows, String requestedBy, Instant createdAt);

	Optional<StudentImport> find(UUID establishmentId, UUID academicYearId, UUID importId);

	void markProcessing(UUID importId, Instant at);

	void markCompleted(UUID importId, int importedCount, int withoutClassroomCount, int invitationCount, Instant at);

	void markFailed(UUID importId, StudentImportFailure failure, List<StudentImportError> errors, Instant at);

	void recordFailedInvitations(UUID importId, int count);

	/** Clôt les imports laissés inachevés par un arrêt de l’application. */
	int failUnfinished(Instant at);
}
