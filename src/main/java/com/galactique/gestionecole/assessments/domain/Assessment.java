package com.galactique.gestionecole.assessments.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** {@code version} change à chaque enregistrement de notes : une saisie faite hors ligne ne peut pas en écraser une autre. */
public record Assessment(UUID id, UUID establishmentId, UUID academicYearId, UUID classroomId, UUID subjectId, UUID periodId,
	String title, LocalDate assessedOn, BigDecimal maxScore, BigDecimal weight, long version, int recordedScores) {
}
