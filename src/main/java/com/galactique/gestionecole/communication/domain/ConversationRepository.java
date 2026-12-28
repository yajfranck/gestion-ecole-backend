package com.galactique.gestionecole.communication.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

/** Toutes les lectures sont bornées par le côté et les écoles du lecteur : une conversation interdite est introuvable. */
public interface ConversationRepository {
	void insert(UUID conversationId, UUID establishmentId, ConversationKind kind, String subject, UUID studentId,
		UUID guardianId, Collection<UUID> employeeIds, Instant at);

	/** Message déjà enregistré par ce compte avec cet identifiant client. */
	record SentMessage(UUID id, UUID conversationId, String body) {
		/** Le contenu ne doit apparaître dans aucun log. */
		@Override
		public String toString() {
			return "SentMessage[id=" + id + "]";
		}
	}

	Optional<SentMessage> findSent(UUID senderAccountId, UUID clientMessageId);

	void insertMessage(UUID conversationId, UUID messageId, UUID clientMessageId, UUID senderAccountId, String senderName, boolean fromSchool,
		String body, Instant at);

	/** Sérialise réponses, lectures et fermeture d'une même conversation. */
	void lock(UUID conversationId);

	void close(UUID conversationId, String actor, Instant at);

	void markRead(UUID conversationId, UUID accountId);

	Optional<Conversation> find(ConversationViewer viewer, UUID conversationId);

	Slice<Conversation> findPage(ConversationViewer viewer, ConversationKind kind, int page, int size);

	Slice<ConversationMessage> findMessages(ConversationViewer viewer, UUID conversationId, int page, int size);

	Optional<ConversationMessage> findMessage(ConversationViewer viewer, UUID conversationId, UUID messageId);

	long countUnread(ConversationViewer viewer);

	/** Tuteur actif disposant d'un accès et lié à cet élève actif de l'établissement. */
	boolean isReachableGuardian(UUID establishmentId, UUID guardianId, UUID studentId);

	/** Employés actifs de l'établissement disposant d'un accès, parmi ceux demandés. */
	int countReachableEmployees(UUID establishmentId, Collection<UUID> employeeIds);

	ConversationRecipients findRecipients(UUID establishmentId, UUID excludedEmployeeId, String search, int limit);
}
