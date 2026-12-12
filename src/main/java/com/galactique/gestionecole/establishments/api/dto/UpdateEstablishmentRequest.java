package com.galactique.gestionecole.establishments.api.dto;

import java.util.EnumSet;
import java.util.Set;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.MissingNode;
import com.galactique.gestionecole.establishments.application.UpdateEstablishmentCommand;
import com.galactique.gestionecole.establishments.domain.EstablishmentType;

public record UpdateEstablishmentRequest(JsonNode code, JsonNode name, JsonNode city, JsonNode types) {
	public UpdateEstablishmentRequest {
		code = code == null ? MissingNode.getInstance() : code;
		name = name == null ? MissingNode.getInstance() : name;
		city = city == null ? MissingNode.getInstance() : city;
		types = types == null ? MissingNode.getInstance() : types;
	}

	public UpdateEstablishmentCommand toCommand() {
		String normalizedCode = readOptionalText(code, "code", 40);
		String normalizedName = readOptionalText(name, "name", 200);
		String normalizedCity = readOptionalText(city, "city", 100);
		Set<EstablishmentType> normalizedTypes = readOptionalTypes();
		if (normalizedCode == null && normalizedName == null && normalizedCity == null
			&& normalizedTypes == null) {
			throw new IllegalArgumentException("At least one establishment field must be provided");
		}
		return new UpdateEstablishmentCommand(normalizedCode, normalizedName, normalizedCity, normalizedTypes);
	}

	private Set<EstablishmentType> readOptionalTypes() {
		if (types instanceof MissingNode) {
			return null;
		}
		if (!types.isArray() || types.isEmpty()) {
			throw new IllegalArgumentException("types must be a non-empty array of establishment types");
		}
		Set<EstablishmentType> parsed = EnumSet.noneOf(EstablishmentType.class);
		for (JsonNode element : types) {
			if (!element.isString()) {
				throw new IllegalArgumentException("types must contain establishment type names");
			}
			parsed.add(parseType(element.stringValue().strip()));
		}
		return parsed;
	}

	private EstablishmentType parseType(String value) {
		try {
			return EstablishmentType.valueOf(value);
		} catch (IllegalArgumentException exception) {
			// Message volontairement explicite : la valeur reçue vient du client, pas d’une donnée interne.
			throw new IllegalArgumentException("Unknown establishment type: " + value);
		}
	}

	private String readOptionalText(JsonNode value, String field, int maxLength) {
		if (value instanceof MissingNode) {
			return null;
		}
		if (!value.isString()) {
			throw new IllegalArgumentException(field + " must be a non-empty string");
		}
		String normalized = value.stringValue().strip();
		if (normalized.isEmpty() || normalized.length() > maxLength) {
			throw new IllegalArgumentException(field + " must contain between 1 and " + maxLength + " characters");
		}
		return normalized;
	}
}