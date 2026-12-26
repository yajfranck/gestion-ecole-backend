package com.galactique.gestionecole.campuses.api.dto;

import java.time.Instant;
import java.util.UUID;

import com.galactique.gestionecole.campuses.domain.Campus;

public record CampusResponse(UUID id, UUID establishmentId, String code, String name, String address, String city,
	String phone, boolean enabled, Instant createdAt, Instant updatedAt) {
	public static CampusResponse from(Campus campus) {
		return new CampusResponse(campus.id(), campus.establishmentId(), campus.code(), campus.name(), campus.address(),
			campus.city(), campus.phone(), campus.enabled(), campus.createdAt(), campus.updatedAt());
	}
}
