package com.galactique.gestionecole.technicaladmins.api.dto;

import java.time.Instant;
import java.util.UUID;

import com.galactique.gestionecole.technicaladmins.domain.TechnicalAdmin;

/** {@code activated} distingue, pour une fiche désactivée, un compte existant d'une invitation jamais acceptée. */
public record TechnicalAdminResponse(UUID id, String firstName, String lastName, String email, TechnicalAdmin.Status status,
	boolean activated, Instant invitationExpiresAt, Instant createdAt) {
	public static TechnicalAdminResponse from(TechnicalAdmin admin) {
		return new TechnicalAdminResponse(admin.id(), admin.firstName(), admin.lastName(), admin.email(), admin.status(),
			admin.userAccountId() != null, admin.invitationExpiresAt(), admin.createdAt());
	}
}
