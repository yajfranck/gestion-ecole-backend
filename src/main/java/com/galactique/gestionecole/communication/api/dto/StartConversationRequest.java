package com.galactique.gestionecole.communication.api.dto;

import java.util.List;
import java.util.UUID;

import com.galactique.gestionecole.communication.application.StartConversationCommand;
import com.galactique.gestionecole.communication.domain.ConversationKind;

public record StartConversationRequest(ConversationKind kind, String subject, String body, UUID studentId, UUID guardianId,
	List<UUID> employeeIds, UUID clientMessageId) {
	public StartConversationCommand toCommand() {
		return new StartConversationCommand(kind, subject, body, studentId, guardianId, employeeIds, clientMessageId);
	}

	/** Le contenu ne doit apparaître dans aucun log. */
	@Override
	public String toString() {
		return "StartConversationRequest[kind=" + kind + "]";
	}
}
