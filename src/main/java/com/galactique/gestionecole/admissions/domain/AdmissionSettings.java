package com.galactique.gestionecole.admissions.domain;

import java.util.List;
import java.util.UUID;

/** Dossier demandé par une école pour un nouvel élève. */
public record AdmissionSettings(boolean open, String instructions, List<DocumentType> documentTypes) {
	/** {@code id} est nul pour une pièce ajoutée. */
	public record DocumentType(UUID id, String label, String instructions, boolean required) { }

	public AdmissionSettings {
		documentTypes = List.copyOf(documentTypes);
	}
}
