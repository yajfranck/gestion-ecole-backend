package com.galactique.gestionecole.admissions.domain;

import java.time.Instant;
import java.util.UUID;

public record ParentRegistration(UUID id, String firstName, String lastName, String email, String tokenHash,
	Instant createdAt, Instant expiresAt, Instant confirmedAt) { }
