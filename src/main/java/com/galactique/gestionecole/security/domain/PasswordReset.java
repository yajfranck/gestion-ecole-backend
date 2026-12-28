package com.galactique.gestionecole.security.domain;

import java.time.Instant;
import java.util.UUID;

public record PasswordReset(UUID id, UUID userAccountId, String email, String tokenHash, Instant createdAt, Instant expiresAt,
	Instant usedAt) {
}
