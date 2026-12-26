package com.galactique.gestionecole.communication.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Conversation vue par un compte : {@code unreadCount} lui est propre. */
public record Conversation(UUID id, UUID establishmentId, String establishmentName, ConversationKind kind, String subject,
	UUID studentId, String studentName, UUID guardianId, String guardianName, List<String> participantNames,
	Instant lastMessageAt, String lastMessagePreview, long unreadCount, boolean closed) {
	public Conversation {
		participantNames = List.copyOf(participantNames);
	}
}
