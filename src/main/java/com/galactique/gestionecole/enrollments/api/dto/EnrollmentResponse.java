package com.galactique.gestionecole.enrollments.api.dto;

import java.time.Instant;
import java.util.UUID;

import com.galactique.gestionecole.enrollments.domain.Enrollment;

public record EnrollmentResponse(UUID id, UUID establishmentId, UUID studentId, UUID academicYearId,
	UUID schoolClassId, UUID classroomId, boolean advanceAccepted, String paymentDecisionBy, Instant createdAt,
    String status, Instant cancelledAt, String cancelledBy, String cancellationReason,
    com.galactique.gestionecole.enrollments.application.EnrollmentPaymentStatus paymentStatus, Boolean repeating) {
	public static EnrollmentResponse from(Enrollment enrollment) { return from(enrollment, null); }

	/** @param paymentStatus null si l’appelant ne peut pas consulter les frais ou si l’inscription est annulée */
	public static EnrollmentResponse from(Enrollment enrollment, com.galactique.gestionecole.enrollments.application.EnrollmentPaymentStatus paymentStatus) {
		return new EnrollmentResponse(enrollment.id(), enrollment.establishmentId(), enrollment.studentId(),
			enrollment.academicYearId(), enrollment.schoolClassId(), enrollment.classroomId(),
			enrollment.advanceAccepted(), enrollment.paymentDecisionBy(), enrollment.createdAt(),
            enrollment.status(), enrollment.cancelledAt(), enrollment.cancelledBy(), enrollment.cancellationReason(), enrollment.active() ? paymentStatus : null,
			enrollment.repeating());
	}
}
