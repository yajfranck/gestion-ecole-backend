package com.galactique.gestionecole.admissions.domain;

import java.time.Instant;
import java.util.UUID;

public record AdmissionDocument(UUID id, UUID requestId, UUID documentTypeId, String label, String fileName, String mediaType,
	long size, String storageKey, Instant uploadedAt) { }
