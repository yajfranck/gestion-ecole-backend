package com.galactique.gestionecole.tuition.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import java.util.List;

public record TuitionFee(UUID id, UUID establishmentId, UUID academicYearId, UUID feeTypeId,
	String feeTypeCode, String feeTypeName, String name,
	BigDecimal amount, String currency, LocalDate dueDate, List<UUID> schoolClassIds, UUID studentId,
	boolean enabled, Instant createdAt, String description) {
	public TuitionFee {
		schoolClassIds = List.copyOf(schoolClassIds);
	}

	/** Portée du frais : toute l’année, des classes ou un seul élève. */
	public boolean appliesTo(UUID student, UUID schoolClass) {
		return (studentId == null || studentId.equals(student))
			&& (schoolClassIds.isEmpty() || schoolClassIds.contains(schoolClass));
	}

	public UUID schoolClassId() {
		return schoolClassIds.size() == 1 ? schoolClassIds.getFirst() : null;
	}
}
