package com.galactique.gestionecole.communication.domain;

import java.time.Instant;
import java.util.UUID;

public record ConversationMessage(UUID id, String senderName, boolean mine, boolean fromSchool, String body, Instant sentAt) {
	/** Le contenu ne doit apparaître dans aucun log. */
	@Override
	public String toString() {
		return "ConversationMessage[id=" + id + "]";
	}
}
