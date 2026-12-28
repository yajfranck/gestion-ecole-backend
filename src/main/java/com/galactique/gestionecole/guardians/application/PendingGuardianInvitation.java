package com.galactique.gestionecole.guardians.application;

import com.galactique.gestionecole.guardians.domain.Guardian;

/** Invitation enregistrée mais pas encore envoyée. */
public record PendingGuardianInvitation(Guardian guardian, String token, String establishmentName) {
	/** Le jeton donne accès au compte : ne jamais l’exposer dans un log. */
	@Override
	public String toString() {
		return "PendingGuardianInvitation[guardianId=" + guardian.id() + "]";
	}
}
