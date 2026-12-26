package com.galactique.gestionecole.remotesessions.api.dto;

import java.time.Instant;
import java.util.UUID;

import com.galactique.gestionecole.remotesessions.domain.RemoteSession;
import com.galactique.gestionecole.remotesessions.domain.RemoteSessionPhase;
import com.galactique.gestionecole.remotesessions.domain.RemoteSessionStatus;

public record RemoteSessionResponse(UUID id, UUID establishmentId, UUID academicYearId, UUID schoolClassId,
	String schoolClassName, UUID subjectId, String subjectName, UUID teacherId, String teacherName, String title,
	String instructions, Instant startsAt, int durationMinutes, String meetingUrl, String replayUrl,
	RemoteSessionStatus status, RemoteSessionPhase phase, String createdBy, Instant createdAt, Instant updatedAt) {
	public static RemoteSessionResponse from(RemoteSession s, Instant now) {
		return new RemoteSessionResponse(s.id(), s.establishmentId(), s.academicYearId(), s.schoolClassId(), s.schoolClassName(),
			s.subjectId(), s.subjectName(), s.teacherId(), s.teacherName(), s.title(), s.instructions(), s.startsAt(),
			s.durationMinutes(), s.meetingUrl(), s.replayUrl(), s.status(), s.phaseAt(now), s.createdBy(), s.createdAt(),
			s.updatedAt());
	}
}
