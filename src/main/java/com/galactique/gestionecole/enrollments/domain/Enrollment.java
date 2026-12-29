package com.galactique.gestionecole.enrollments.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** {@code classroomId} est null tant qu’un élève importé n’a pas été affecté à une salle ; {@code repeating} tant que l’école ne l’a pas indiqué. */
public record Enrollment(UUID id, UUID establishmentId, UUID studentId, UUID academicYearId,
	UUID schoolClassId, UUID classroomId, boolean advanceAccepted, String paymentDecisionBy, Instant createdAt,
    String status, Instant cancelledAt, String cancelledBy, String cancellationReason, Boolean repeating) {
	public Enrollment(UUID id, UUID establishmentId, UUID studentId, UUID academicYearId, UUID schoolClassId, UUID classroomId,
		boolean advanceAccepted, String paymentDecisionBy, Instant createdAt, String status, Instant cancelledAt,
		String cancelledBy, String cancellationReason) {
		this(id, establishmentId, studentId, academicYearId, schoolClassId, classroomId, advanceAccepted, paymentDecisionBy,
			createdAt, status, cancelledAt, cancelledBy, cancellationReason, null);
	}
    public boolean active() { return "ACTIVE".equals(status); }
    public Enrollment(UUID id,UUID establishmentId,UUID studentId,UUID academicYearId,UUID schoolClassId,UUID classroomId,
        boolean advanceAccepted,String paymentDecisionBy,Instant createdAt) {
        this(id,establishmentId,studentId,academicYearId,schoolClassId,classroomId,advanceAccepted,paymentDecisionBy,createdAt,"ACTIVE",null,null,null);
    }
	public Enrollment {
		Objects.requireNonNull(id, "id must not be null");
		Objects.requireNonNull(establishmentId, "establishmentId must not be null");
		Objects.requireNonNull(studentId, "studentId must not be null");
		Objects.requireNonNull(academicYearId, "academicYearId must not be null");
		Objects.requireNonNull(schoolClassId, "schoolClassId must not be null");
		Objects.requireNonNull(createdAt, "createdAt must not be null");
	}
}
