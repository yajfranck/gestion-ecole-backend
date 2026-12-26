package com.galactique.gestionecole.communication.domain;

import java.time.Instant;
import java.util.UUID;

public record ReceivedAnnouncement(UUID id, UUID establishmentId, String establishmentName, String title, String body,
	Instant publishedAt, boolean read) {
}
