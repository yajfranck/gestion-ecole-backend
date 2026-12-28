package com.galactique.gestionecole.communication.api.dto;

import java.util.UUID;

public record SendMessageRequest(String body, UUID clientMessageId) {
	/** Le contenu ne doit apparaître dans aucun log. */
	@Override
	public String toString() {
		return "SendMessageRequest[]";
	}
}
