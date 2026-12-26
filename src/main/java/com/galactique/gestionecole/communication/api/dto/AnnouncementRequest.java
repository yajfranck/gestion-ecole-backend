package com.galactique.gestionecole.communication.api.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.galactique.gestionecole.communication.application.AnnouncementCommand;
import com.galactique.gestionecole.communication.domain.AnnouncementAudience;

/** Création ou modification partielle ; les champs sont contrôlés par le service. */
public record AnnouncementRequest(UUID academicYearId, String title, String body, AnnouncementAudience audience,
	List<UUID> schoolClassIds, Instant expiresAt, Boolean clearExpiresAt) {
	public AnnouncementCommand toCommand() {
		return new AnnouncementCommand(academicYearId, title, body, audience, schoolClassIds, expiresAt,
			Boolean.TRUE.equals(clearExpiresAt));
	}
}
