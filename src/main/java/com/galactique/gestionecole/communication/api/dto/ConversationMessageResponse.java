package com.galactique.gestionecole.communication.api.dto;

import java.time.Instant;
import java.util.UUID;

import com.galactique.gestionecole.communication.domain.ConversationMessage;

public record ConversationMessageResponse(UUID id, String senderName, boolean mine, boolean fromSchool, String body,
	Instant sentAt) {
	public static ConversationMessageResponse from(ConversationMessage m) {
		return new ConversationMessageResponse(m.id(), m.senderName(), m.mine(), m.fromSchool(), m.body(), m.sentAt());
	}

	/** Le contenu ne doit apparaître dans aucun log. */
	@Override
	public String toString() {
		return "ConversationMessageResponse[id=" + id + "]";
	}
}
