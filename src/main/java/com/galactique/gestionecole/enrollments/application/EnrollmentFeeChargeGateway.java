package com.galactique.gestionecole.enrollments.application;

import com.galactique.gestionecole.enrollments.domain.Enrollment;
import com.galactique.gestionecole.employees.application.EmployeeActor;
import java.util.List;

public interface EnrollmentFeeChargeGateway {
	/**
	 * Crée les créances et échéanciers des frais applicables. Aucun versement n'est demandé ni enregistré ici :
	 * l'encaissement est le seul point de paiement.
	 *
	 * @param deferralApprovalReason accord donné d'avance aux modalités à approuver (import) ; {@code null} sinon
	 */
	void applyFees(Enrollment enrollment, List<EnrollmentFinancialSelection> financialSelections,
		String deferralApprovalReason, EmployeeActor actor);

	/** Situation par élève ayant au moins une créance ; null si la gestion des frais n’est pas incluse dans la licence. */
	java.util.Map<java.util.UUID, EnrollmentPaymentStatus> paymentStatuses(java.util.UUID establishmentId, java.util.UUID academicYearId);
}
