package com.galactique.gestionecole.communication.application;

import java.util.List;
import java.util.UUID;

import com.galactique.gestionecole.communication.domain.ConversationKind;

public record StartConversationCommand(ConversationKind kind, String subject, String body, UUID studentId, UUID guardianId,
	List<UUID> employeeIds, UUID clientMessageId) {
	/** Le contenu ne doit apparaître dans aucun log. */
	@Override
	public String toString() {
		return "StartConversationCommand[kind=" + kind + "]";
	}
}
