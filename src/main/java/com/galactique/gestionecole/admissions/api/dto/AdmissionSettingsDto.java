package com.galactique.gestionecole.admissions.api.dto;

import java.util.List;
import java.util.UUID;

import com.galactique.gestionecole.admissions.domain.AdmissionSettings;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Même forme en lecture et en écriture ; {@code id} est absent pour une pièce ajoutée. */
public record AdmissionSettingsDto(@NotNull Boolean open, @Size(max = 2000) String instructions,
	@NotNull @Size(max = 20) List<@NotNull @Valid DocumentType> documentTypes) {
	public record DocumentType(UUID id, @NotBlank @Size(max = 150) String label, @Size(max = 500) String instructions,
		@NotNull Boolean required) { }

	public static AdmissionSettingsDto from(AdmissionSettings settings) {
		return new AdmissionSettingsDto(settings.open(), settings.instructions(), settings.documentTypes().stream()
			.map(type -> new DocumentType(type.id(), type.label(), type.instructions(), type.required())).toList());
	}

	public AdmissionSettings toSettings() {
		return new AdmissionSettings(open, text(instructions), documentTypes.stream()
			.map(type -> new AdmissionSettings.DocumentType(type.id(), type.label().strip(), text(type.instructions()), type.required())).toList());
	}

	private static String text(String value) {
		return value == null || value.isBlank() ? null : value.strip();
	}
}
