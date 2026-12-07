package com.galactique.gestionecole.schoolclasses.domain;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * Niveau permanent de l’établissement, par exemple « Sixième ». La classe ne dépend plus de
 * l’année scolaire : c’est la salle (« Sixième A ») qui porte l’année, la capacité et les
 * inscriptions.
 */
public record SchoolClass(UUID id, UUID establishmentId, String code, String name, String series,
	boolean enabled, Instant createdAt, Instant updatedAt) {
	public SchoolClass {
		Objects.requireNonNull(id, "id must not be null");
		Objects.requireNonNull(establishmentId, "establishmentId must not be null");
		code = required(code, "code", 40).toUpperCase(Locale.ROOT);
		name = required(name, "name", 100);
		series = normalizeSeries(series);
		Objects.requireNonNull(createdAt, "createdAt must not be null");
		Objects.requireNonNull(updatedAt, "updatedAt must not be null");
	}

	public static String normalizeSeries(String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		String normalized = value.strip();
		if (normalized.length() > 100) {
			throw new IllegalArgumentException("series must contain at most 100 characters");
		}
		return normalized;
	}

	private static String required(String value, String field, int maxLength) {
		Objects.requireNonNull(value, field + " must not be null");
		String normalized = value.strip();
		if (normalized.isBlank() || normalized.length() > maxLength) {
			throw new IllegalArgumentException(field + " must contain between 1 and " + maxLength + " characters");
		}
		return normalized;
	}
}
