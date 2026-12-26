package com.galactique.gestionecole.remotesessions.domain;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/** Les libellés de classe, matière et enseignant sont relus en base et ignorés à l'écriture. */
public record RemoteSession(UUID id, UUID establishmentId, UUID academicYearId, UUID schoolClassId, String schoolClassName,
	UUID subjectId, String subjectName, UUID teacherId, String teacherName, String title, String instructions,
	Instant startsAt, int durationMinutes, String meetingUrl, String replayUrl, RemoteSessionStatus status,
	boolean notifyGuardians, String createdBy, Instant createdAt, Instant updatedAt) {
	public Instant endsAt() {
		return startsAt.plus(durationMinutes, ChronoUnit.MINUTES);
	}

	public RemoteSessionPhase phaseAt(Instant now) {
		if (now.isBefore(startsAt)) {
			return RemoteSessionPhase.UPCOMING;
		}
		return now.isBefore(endsAt()) ? RemoteSessionPhase.LIVE : RemoteSessionPhase.PAST;
	}
}
