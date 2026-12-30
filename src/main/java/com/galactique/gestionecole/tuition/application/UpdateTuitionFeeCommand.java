package com.galactique.gestionecole.tuition.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.galactique.gestionecole.tuition.domain.PaymentPlanTerms;

/**
 * Mêmes données qu'à la création. {@code schoolClassIds} est la liste complète voulue, vide pour un frais annuel ou individuel.
 * Sans {@code paymentTerms} ni {@code removePaymentTerms}, le règlement propre au frais est conservé.
 */
public record UpdateTuitionFeeCommand(String name, UUID feeTypeId, String description, BigDecimal amount, String currency,
	LocalDate dueDate, List<UUID> schoolClassIds, UUID studentId, PaymentPlanTerms paymentTerms, boolean removePaymentTerms, String deferralApprovalReason) {
	public UpdateTuitionFeeCommand {
		schoolClassIds = schoolClassIds == null ? List.of() : List.copyOf(schoolClassIds);
	}
}
