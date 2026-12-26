package com.galactique.gestionecole.remotesessions.api.dto;

import java.time.Instant;
import java.util.UUID;

import com.galactique.gestionecole.remotesessions.application.RemoteSessionCommand;

/** Un champ absent ou nul reste inchangé ; un texte vide efface {@code instructions} ou {@code replayUrl}. */
public record UpdateRemoteSessionRequest(UUID subjectId, UUID teacherId, String title, String instructions, Instant startsAt,
	Integer durationMinutes, String meetingUrl, String replayUrl, Boolean notifyGuardians) {
	public RemoteSessionCommand toCommand() {
		return new RemoteSessionCommand(null, subjectId, teacherId, title, instructions, startsAt, durationMinutes, meetingUrl,
			replayUrl, notifyGuardians);
	}
}
