package com.galactique.gestionecole.campuses.domain;

import java.time.Instant;
import java.util.UUID;

/** Site d'un établissement. Un campus archivé reste référencé par les salles des années terminées. */
public record Campus(UUID id, UUID establishmentId, String code, String name, String address, String city,
	String phone, boolean enabled, Instant createdAt, Instant updatedAt) {
}
