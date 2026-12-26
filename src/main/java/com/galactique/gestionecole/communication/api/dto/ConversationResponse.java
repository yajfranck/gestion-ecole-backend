package com.galactique.gestionecole.communication.api.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.galactique.gestionecole.communication.domain.Conversation;
import com.galactique.gestionecole.communication.domain.ConversationKind;

public record ConversationResponse(UUID id, UUID establishmentId, String establishmentName, ConversationKind kind,
	String subject, UUID studentId, String studentName, String guardianName, List<String> participantNames,
	Instant lastMessageAt, String lastMessagePreview, long unreadCount, boolean closed) {
	public static ConversationResponse from(Conversation c) {
		return new ConversationResponse(c.id(), c.establishmentId(), c.establishmentName(), c.kind(), c.subject(), c.studentId(),
			c.studentName(), c.guardianName(), c.participantNames(), c.lastMessageAt(), c.lastMessagePreview(), c.unreadCount(),
			c.closed());
	}

	/** Le contenu ne doit apparaître dans aucun log. */
	@Override
	public String toString() {
		return "ConversationResponse[id=" + id + "]";
	}
}
