package com.galactique.gestionecole.remotesessions.api.dto;

import java.util.UUID;

import com.galactique.gestionecole.remotesessions.domain.ParticipationStatus;
import com.galactique.gestionecole.remotesessions.domain.StudentParticipation;

public record StudentParticipationResponse(UUID studentId, String studentNumber, String studentName, ParticipationStatus status) {
	public static StudentParticipationResponse from(StudentParticipation p) {
		return new StudentParticipationResponse(p.studentId(), p.studentNumber(), p.studentName(), p.status());
	}
}
