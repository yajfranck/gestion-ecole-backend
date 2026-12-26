package com.galactique.gestionecole.communication.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.galactique.gestionecole.communication.domain.AnnouncementAudience;

/** En modification, un champ nul reste inchangé ; {@code clearExpiresAt} retire l'expiration. */
public record AnnouncementCommand(UUID academicYearId, String title, String body, AnnouncementAudience audience,
	List<UUID> schoolClassIds, Instant expiresAt, boolean clearExpiresAt) {
}
