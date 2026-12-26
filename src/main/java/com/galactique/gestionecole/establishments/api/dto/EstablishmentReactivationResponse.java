package com.galactique.gestionecole.establishments.api.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.galactique.gestionecole.establishments.application.ReactivatedEstablishment;

/** Réponse établissement habituelle, complétée du nombre d'employés rouverts et laissés inactifs. */
public record EstablishmentReactivationResponse(@JsonUnwrapped EstablishmentResponse establishment,
	int reactivatedEmployees, int skippedEmployees) {
	public static EstablishmentReactivationResponse from(ReactivatedEstablishment result) {
		return new EstablishmentReactivationResponse(EstablishmentResponse.from(result.establishment()),
			result.reactivatedEmployees(), result.skippedEmployees());
	}
}
