package com.galactique.gestionecole.guardians.application;

import com.galactique.gestionecole.guardians.domain.GuardianRelationship;

/** Modification partielle : null conserve la valeur ; un téléphone ou une adresse postale blancs sont effacés. */
public record UpdateGuardianCommand(String firstName, String lastName, String email, String phone,
	String postalAddress, GuardianRelationship relationship) {
}
