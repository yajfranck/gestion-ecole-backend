package com.galactique.gestionecole.admissions.api.dto;

import java.math.BigDecimal;
import java.util.UUID;

import com.galactique.gestionecole.tuition.application.FirstRequiredFeeService.RequiredFee;

/** Frais à régler avant l'invitation du parent. */
public record RequiredFeeResponse(UUID academicYearId, String academicYearName, UUID feeTypeId, String feeTypeName, String name,
	BigDecimal amount, BigDecimal balance, String currency, boolean enrollmentRequired, boolean settled) {
	public static RequiredFeeResponse from(RequiredFee fee) {
		return new RequiredFeeResponse(fee.academicYearId(), fee.academicYearName(), fee.feeTypeId(), fee.feeTypeName(), fee.name(),
			fee.amount(), fee.balance(), fee.currency(), fee.enrollmentRequired(), fee.settled());
	}
}
