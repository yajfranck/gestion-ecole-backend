package com.galactique.gestionecole.communication.api.dto;

import java.time.Instant;
import java.util.UUID;

import com.galactique.gestionecole.communication.domain.ReceivedAnnouncement;

public record ReceivedAnnouncementResponse(UUID id, UUID establishmentId, String establishmentName, String title, String body,
	Instant publishedAt, boolean read) {
	public static ReceivedAnnouncementResponse from(ReceivedAnnouncement a) {
		return new ReceivedAnnouncementResponse(a.id(), a.establishmentId(), a.establishmentName(), a.title(), a.body(),
			a.publishedAt(), a.read());
	}
}
