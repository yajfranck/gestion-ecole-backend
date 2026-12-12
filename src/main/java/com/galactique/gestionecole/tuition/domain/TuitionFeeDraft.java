package com.galactique.gestionecole.tuition.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import java.util.List;

public record TuitionFeeDraft(UUID establishmentId, UUID academicYearId, UUID feeTypeId,
	String feeTypeCode, String feeTypeName, String name,
	BigDecimal amount, String currency, LocalDate dueDate, List<UUID> schoolClassIds, UUID studentId, String description) {
	public TuitionFeeDraft(UUID establishmentId, UUID academicYearId, UUID feeTypeId, String feeTypeCode,
		String feeTypeName, String name, BigDecimal amount, String currency, LocalDate dueDate,
		List<UUID> schoolClassIds, UUID studentId) {
		this(establishmentId, academicYearId, feeTypeId, feeTypeCode, feeTypeName, name, amount, currency, dueDate,
			schoolClassIds, studentId, null);
	}

	public TuitionFeeDraft {
		schoolClassIds = List.copyOf(schoolClassIds);
	}
}
