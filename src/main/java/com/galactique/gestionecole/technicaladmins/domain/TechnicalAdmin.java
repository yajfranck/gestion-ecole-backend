package com.galactique.gestionecole.technicaladmins.domain;

import java.time.Instant;
import java.util.UUID;

/** Administrateur de la plateforme invité par le super administrateur. Le compte n'existe qu'après acceptation. */
public record TechnicalAdmin(UUID id, String firstName, String lastName, String email, UUID userAccountId, boolean enabled,
	String invitationTokenHash, Instant invitationExpiresAt, String createdBy, Instant createdAt) {
	public enum Status { INVITED, ACTIVE, DISABLED }

	public Status status() {
		if (!enabled) {
			return Status.DISABLED;
		}
		return userAccountId == null ? Status.INVITED : Status.ACTIVE;
	}
}
