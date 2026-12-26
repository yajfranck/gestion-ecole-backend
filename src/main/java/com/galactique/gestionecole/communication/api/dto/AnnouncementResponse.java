package com.galactique.gestionecole.communication.api.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.galactique.gestionecole.communication.domain.Announcement;
import com.galactique.gestionecole.communication.domain.AnnouncementAudience;
import com.galactique.gestionecole.communication.domain.AnnouncementStatus;

public record AnnouncementResponse(UUID id, UUID establishmentId, UUID academicYearId, String title, String body,
	AnnouncementAudience audience, List<UUID> schoolClassIds, AnnouncementStatus status, Instant publishedAt,
	Instant expiresAt, String createdBy, Instant createdAt, Instant updatedAt, long readCount, long recipientCount) {
	public static AnnouncementResponse from(Announcement a) {
		return new AnnouncementResponse(a.id(), a.establishmentId(), a.academicYearId(), a.title(), a.body(), a.audience(),
			a.schoolClassIds(), a.status(), a.publishedAt(), a.expiresAt(), a.createdBy(), a.createdAt(), a.updatedAt(),
			a.readCount(), a.recipientCount());
	}
}
