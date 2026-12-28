package com.galactique.gestionecole.admissions.domain;

import java.time.Instant;
import java.util.UUID;

/** Le téléphone manque aux inscriptions antérieures à la V47. */
public record ParentRegistration(UUID id, String firstName, String lastName, String email, String phone, String tokenHash,
	Instant createdAt, Instant expiresAt, Instant confirmedAt) { }
