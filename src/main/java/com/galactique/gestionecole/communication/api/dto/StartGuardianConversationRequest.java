package com.galactique.gestionecole.communication.api.dto;

import java.util.UUID;

public record StartGuardianConversationRequest(UUID establishmentId, UUID studentId, String subject, String body,
	UUID clientMessageId) {
	/** Le contenu ne doit apparaître dans aucun log. */
	@Override
	public String toString() {
		return "StartGuardianConversationRequest[studentId=" + studentId + "]";
	}
}
