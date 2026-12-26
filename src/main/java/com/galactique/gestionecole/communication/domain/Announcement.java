package com.galactique.gestionecole.communication.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** @param schoolClassIds classes visées ; vide pour toute l'audience */
public record Announcement(UUID id, UUID establishmentId, UUID academicYearId, String title, String body,
	AnnouncementAudience audience, List<UUID> schoolClassIds, AnnouncementStatus status, Instant publishedAt,
	Instant expiresAt, String createdBy, Instant createdAt, Instant updatedAt, long readCount, long recipientCount) {
	public Announcement {
		schoolClassIds = List.copyOf(schoolClassIds);
	}
}
