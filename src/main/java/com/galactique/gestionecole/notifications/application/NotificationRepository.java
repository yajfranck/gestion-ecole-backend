package com.galactique.gestionecole.notifications.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface NotificationRepository {
	record Usage(int used, int failed) { }

	record Recipient(UUID guardianId, String phone) { }

	record Message(UUID id, String body, int attempts, Instant createdAt, String phone) { }

	Optional<NotificationSettings> findSettings(UUID establishmentId);
	void saveSettings(UUID establishmentId, NotificationSettings value, String username, Instant at);
	/** SMS envoyés ou en attente, et SMS en échec, depuis {@code since}. */
	Usage usage(UUID establishmentId, Instant since);
	Optional<String> findFirstName(UUID studentId);
	List<Recipient> findRecipients(UUID studentId);
	void enqueue(UUID guardianId, GuardianNotice notice, String body, Instant at);
	List<Message> findDue(Instant at, int limit);
	/** Réserve un message ; faux si une autre instance l'a pris. */
	boolean claim(Message message, Instant retryAt);
	void close(UUID id, String status, Instant at);
}
