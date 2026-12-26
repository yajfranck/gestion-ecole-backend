package com.galactique.gestionecole.remotesessions.api.dto;

import java.time.Instant;
import java.util.UUID;

import com.galactique.gestionecole.remotesessions.application.RemoteSessionCommand;

/** Contrôlé par le service ; {@code notifyGuardians} vaut {@code true} par défaut. */
public record CreateRemoteSessionRequest(UUID schoolClassId, UUID subjectId, UUID teacherId, String title,
	String instructions, Instant startsAt, Integer durationMinutes, String meetingUrl, Boolean notifyGuardians) {
	public RemoteSessionCommand toCommand() {
		return new RemoteSessionCommand(schoolClassId, subjectId, teacherId, title, instructions, startsAt, durationMinutes,
			meetingUrl, null, notifyGuardians);
	}
}
