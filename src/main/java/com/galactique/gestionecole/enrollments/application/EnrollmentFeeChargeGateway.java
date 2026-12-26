package com.galactique.gestionecole.enrollments.application;

import com.galactique.gestionecole.enrollments.domain.Enrollment;
import com.galactique.gestionecole.employees.application.EmployeeActor;
import java.util.List;

public interface EnrollmentFeeChargeGateway {
	List<EnrollmentPaymentReceipt> applyFeesAndRecordPayments(Enrollment enrollment,
		List<EnrollmentPaymentInput> payments, List<EnrollmentFinancialSelection> financialSelections, EmployeeActor actor);

	/** Crée les créances applicables sans exiger le versement habituellement dû à l’inscription. */
	void applyFeesLeavingBalanceDue(Enrollment enrollment, String deferralApprovalReason, EmployeeActor actor);

	/** Situation par élève ayant au moins une créance ; null si la gestion des frais n’est pas incluse dans la licence. */
	java.util.Map<java.util.UUID, EnrollmentPaymentStatus> paymentStatuses(java.util.UUID establishmentId, java.util.UUID academicYearId);
}
