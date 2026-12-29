package com.galactique.gestionecole.attendance.api.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import com.galactique.gestionecole.attendance.domain.AbsenceJustification;
import com.galactique.gestionecole.attendance.domain.AbsenceJustificationStatus;

/** Vue de l'école ; {@code fileName} est null sans pièce jointe. */
public record AbsenceJustificationResponse(UUID id, UUID studentId, String studentName, LocalDate startsOn, LocalDate endsOn,
	String reason, AbsenceJustificationStatus status, String fileName, String submittedBy, Instant submittedAt,
	String reviewedBy, Instant reviewedAt, String reviewComment) {
	public static AbsenceJustificationResponse from(AbsenceJustification item) {
		return new AbsenceJustificationResponse(item.id(), item.studentId(), item.studentName(), item.startsOn(), item.endsOn(),
			item.reason(), item.status(), item.document() == null ? null : item.document().fileName(), item.submittedBy(),
			item.submittedAt(), item.reviewedBy(), item.reviewedAt(), item.reviewComment());
	}
}
