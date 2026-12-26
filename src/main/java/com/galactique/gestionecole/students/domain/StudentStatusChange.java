package com.galactique.gestionecole.students.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Changement tracé du dossier ; {@code fromStatus} est nul à la création de la fiche. */
public record StudentStatusChange(UUID id, UUID establishmentId, UUID studentId, StudentStatus fromStatus,
	StudentStatus toStatus, String reason, LocalDate effectiveDate, String destinationSchool, String changedBy,
	Instant changedAt) {
}
