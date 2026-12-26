package com.galactique.gestionecole.communication.domain;

import java.util.Set;
import java.util.UUID;

/**
 * Compte destinataire et écoles où il peut lire, selon ses emplois, ses liens tuteur et les licences.
 */
public record AnnouncementReader(UUID accountId, Set<UUID> staffSchools, Set<UUID> guardianSchools) {
	public AnnouncementReader {
		staffSchools = Set.copyOf(staffSchools);
		guardianSchools = Set.copyOf(guardianSchools);
	}
}
