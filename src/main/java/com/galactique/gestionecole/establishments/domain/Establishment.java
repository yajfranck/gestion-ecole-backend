package com.galactique.gestionecole.establishments.domain;

import java.time.Instant;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** {@code city} est null tant que la ville n’a pas été renseignée. */
public record Establishment(UUID id, String code, String name, String city, Set<EstablishmentType> types, boolean enabled,
	Instant createdAt, Instant updatedAt) {
	public Establishment {
		Objects.requireNonNull(id, "id must not be null");
		Objects.requireNonNull(code, "code must not be null");
		code = code.strip().toUpperCase(Locale.ROOT);
		if (code.isBlank() || code.length() > 40) {
			throw new IllegalArgumentException("Code must contain between 1 and 40 characters");
		}
		Objects.requireNonNull(name, "name must not be null");
		name = name.strip();
		if (name.isBlank() || name.length() > 200) {
			throw new IllegalArgumentException("Name must contain between 1 and 200 characters");
		}
		city = city == null || city.isBlank() ? null : city.strip();
		if (city != null && city.length() > 100) {
			throw new IllegalArgumentException("City must contain at most 100 characters");
		}
		Objects.requireNonNull(types, "types must not be null");
		// Ensemble vide toléré pour les établissements antérieurs à l’introduction des cycles : la
		// migration n’invente aucun type. Les créations et modifications l’exigent côté application.
		types = Collections.unmodifiableSet(types.isEmpty()
			? EnumSet.noneOf(EstablishmentType.class)
			: EnumSet.copyOf(types));
		Objects.requireNonNull(createdAt, "createdAt must not be null");
		Objects.requireNonNull(updatedAt, "updatedAt must not be null");
	}

	/**
	 * Sous-systèmes déduits des cycles déclarés. Rien n’est stocké : la donnée ne peut donc pas
	 * diverger des cycles, et un établissement bilingue en expose naturellement deux.
	 */
	public Set<EducationSubsystem> subsystems() {
		Set<EducationSubsystem> subsystems = EnumSet.noneOf(EducationSubsystem.class);
		types.forEach(type -> subsystems.add(type.subsystem()));
		return Collections.unmodifiableSet(subsystems);
	}
}