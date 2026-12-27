package com.galactique.gestionecole.guardians.api.dto;

import java.util.UUID;

import com.galactique.gestionecole.guardians.domain.Guardian;

/** {@code accountActive} vaut false tant que le tuteur n’a pas activé son accès. */
public record GuardianResponse(UUID id, String firstName, String lastName, String email, String phone, String postalAddress, com.galactique.gestionecole.guardians.domain.GuardianRelationship relationship,
	boolean accountActive) {
	public static GuardianResponse from(Guardian guardian) {
		return new GuardianResponse(guardian.id(), guardian.firstName(), guardian.lastName(), guardian.email(), guardian.phone(), guardian.postalAddress(), guardian.relationship(),
			guardian.userAccountId() != null);
	}
}