package com.galactique.gestionecole.attendance.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** {@code document} est null quand le tuteur n'a joint aucune pièce. */
public record AbsenceJustification(UUID id, UUID establishmentId, UUID academicYearId, UUID studentId, String studentName,
	LocalDate startsOn, LocalDate endsOn, String reason, AbsenceJustificationStatus status, Document document,
	String submittedBy, Instant submittedAt, String reviewedBy, Instant reviewedAt, String reviewComment) {

	public record Document(String fileName, String mediaType, long size, String storageKey) { }

	public boolean pending() { return status == AbsenceJustificationStatus.PENDING; }
}
