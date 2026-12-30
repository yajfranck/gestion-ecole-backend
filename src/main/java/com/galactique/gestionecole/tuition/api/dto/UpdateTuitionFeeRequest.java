package com.galactique.gestionecole.tuition.api.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.galactique.gestionecole.tuition.application.UpdateTuitionFeeCommand;
import com.galactique.gestionecole.tuition.domain.PaymentPlanTerms;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UpdateTuitionFeeRequest(
	@NotBlank @Size(max = 120) String name,
	@NotNull UUID feeTypeId,
	@Size(max = 500) String description,
	@NotNull @DecimalMin(value = "0.00", inclusive = false) @Digits(integer = 10, fraction = 2) BigDecimal amount,
	@NotBlank @Pattern(regexp = "[A-Za-z]{3}") String currency,
	@NotNull LocalDate dueDate,
	List<@NotNull UUID> schoolClassIds,
	UUID studentId,
	PaymentPlanTerms paymentTerms,
	Boolean removePaymentTerms,
	@Size(max = 1000) String deferralApprovalReason) {
	public UpdateTuitionFeeCommand toCommand() {
		return new UpdateTuitionFeeCommand(name, feeTypeId, description, amount, currency, dueDate, schoolClassIds, studentId,
			paymentTerms, Boolean.TRUE.equals(removePaymentTerms), deferralApprovalReason);
	}
}
