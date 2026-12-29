package com.galactique.gestionecole.attendance.api.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import com.galactique.gestionecole.attendance.domain.AbsenceJustification;
import com.galactique.gestionecole.attendance.domain.AbsenceJustificationStatus;

/** Vue du tuteur, sans l'identité de l'employé qui a répondu. */
public record GuardianAbsenceJustificationResponse(UUID id, LocalDate startsOn, LocalDate endsOn, String reason,
	AbsenceJustificationStatus status, String fileName, Instant submittedAt, Instant reviewedAt, String reviewComment) {
	public static GuardianAbsenceJustificationResponse from(AbsenceJustification item) {
		return new GuardianAbsenceJustificationResponse(item.id(), item.startsOn(), item.endsOn(), item.reason(), item.status(),
			item.document() == null ? null : item.document().fileName(), item.submittedAt(), item.reviewedAt(), item.reviewComment());
	}
}
