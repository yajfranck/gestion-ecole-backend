package com.galactique.gestionecole.enrollments.application;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Règle des frais bloquants appliquée au rattachement d'élèves inscrits à une salle.
 * Implémentée par le module des frais scolaires, qui seul connaît créances et ordre de paiement.
 */
public interface ClassroomAssignmentPaymentGateway {
	/**
	 * @return l'éligibilité par élève ; une map vide si l'établissement n'a pas la fonctionnalité
	 * {@code TUITION}, auquel cas la règle financière ne s'applique pas.
	 */
	Map<UUID, PaymentEligibility> evaluate(UUID establishmentId, UUID academicYearId, Collection<UUID> studentIds);

	/** Même forme JSON que {@code PaymentOrder.Eligibility}, déjà exposée par les créances. */
	record PaymentEligibility(boolean enabled, String mode, int priority, boolean blocked, List<BlockingFee> blockingFees) {
		public PaymentEligibility {
			blockingFees = List.copyOf(blockingFees);
		}
	}

	record BlockingFee(UUID chargeId, UUID feeId, UUID feeTypeId, String name, int priority,
		BigDecimal remainingDue, BigDecimal remainingTotal, String currency) {
	}
}
