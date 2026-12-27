package com.galactique.gestionecole.admissions.api.dto;

import java.time.Instant;
import java.util.UUID;

import com.galactique.gestionecole.admissions.domain.AdmissionDocument;

public record AdmissionDocumentResponse(UUID id, UUID documentTypeId, String label, String fileName, String mediaType, long size,
	Instant uploadedAt) {
	public static AdmissionDocumentResponse from(AdmissionDocument item) {
		return new AdmissionDocumentResponse(item.id(), item.documentTypeId(), item.label(), item.fileName(), item.mediaType(), item.size(),
			item.uploadedAt());
	}
}
