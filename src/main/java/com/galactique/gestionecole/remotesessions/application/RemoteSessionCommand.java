package com.galactique.gestionecole.remotesessions.application;

import java.time.Instant;
import java.util.UUID;

/**
 * En modification, un champ nul reste inchangé et un texte vide efface {@code instructions} ou {@code replayUrl}.
 * {@code schoolClassId} n'est lu qu'à la création et {@code replayUrl} qu'en modification.
 */
public record RemoteSessionCommand(UUID schoolClassId, UUID subjectId, UUID teacherId, String title, String instructions,
	Instant startsAt, Integer durationMinutes, String meetingUrl, String replayUrl, Boolean notifyGuardians) {
}
