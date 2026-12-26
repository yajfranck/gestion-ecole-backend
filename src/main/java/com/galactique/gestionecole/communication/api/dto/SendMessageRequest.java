package com.galactique.gestionecole.communication.api.dto;

public record SendMessageRequest(String body) {
	/** Le contenu ne doit apparaître dans aucun log. */
	@Override
	public String toString() {
		return "SendMessageRequest[]";
	}
}
