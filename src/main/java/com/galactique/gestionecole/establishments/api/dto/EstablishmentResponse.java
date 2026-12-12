package com.galactique.gestionecole.establishments.api.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.galactique.gestionecole.establishments.domain.EducationSubsystem;
import com.galactique.gestionecole.establishments.domain.Establishment;
import com.galactique.gestionecole.establishments.domain.EstablishmentType;

public record EstablishmentResponse(UUID id, String code, String name, String city, List<EstablishmentType> types,
	List<EducationSubsystem> subsystems, boolean enabled, Instant createdAt, Instant updatedAt) {
	public static EstablishmentResponse from(Establishment establishment) {
		// Le domaine conserve les cycles dans un EnumSet : l’ordre de déclaration rend la réponse stable.
		return new EstablishmentResponse(establishment.id(), establishment.code(), establishment.name(),
			establishment.city(),
			List.copyOf(establishment.types()), List.copyOf(establishment.subsystems()),
			establishment.enabled(), establishment.createdAt(), establishment.updatedAt());
	}
}
