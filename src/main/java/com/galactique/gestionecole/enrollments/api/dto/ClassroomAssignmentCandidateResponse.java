package com.galactique.gestionecole.enrollments.api.dto;

import java.util.UUID;

import com.galactique.gestionecole.enrollments.application.ClassroomAssignmentApplicationService;
import com.galactique.gestionecole.enrollments.application.ClassroomAssignmentPaymentGateway;

/** {@code paymentEligibility} est nul sans {@code can_tuition_read} ou sans la fonctionnalité TUITION. */
public record ClassroomAssignmentCandidateResponse(UUID studentId, String studentNumber, String firstName,
	String lastName, UUID enrollmentId, UUID enrolledSchoolClassId, String enrolledClassName, UUID currentClassroomId,
	String currentClassroomName, boolean eligible, String ineligibilityCode,
	ClassroomAssignmentPaymentGateway.PaymentEligibility paymentEligibility) {

	public static ClassroomAssignmentCandidateResponse from(ClassroomAssignmentApplicationService.Candidate candidate,
		boolean includeFinancialDetails) {
		var student = candidate.student();
		return new ClassroomAssignmentCandidateResponse(student.studentId(), student.studentNumber(),
			student.firstName(), student.lastName(), student.enrollmentId(), student.schoolClassId(),
			student.className(), student.classroomId(), student.classroomName(), candidate.eligible(),
			candidate.ineligibilityCode() == null ? null : candidate.ineligibilityCode().name(),
			includeFinancialDetails ? candidate.paymentEligibility() : null);
	}
}
