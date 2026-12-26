package com.galactique.gestionecole.establishments.application;

import java.util.UUID;

public interface EstablishmentEmployeeDeactivation {
	/** Désactive les employés actifs en retenant qu'ils l'ont été par la fermeture de l'établissement. */
	void disableEmployeeForEstablishment(UUID establishmentId);

	/** Réactive, sans envoi de courriel, les seuls employés désactivés par la fermeture de l'établissement. */
	EmployeeReactivation reactivateEmployeesForEstablishment(UUID establishmentId);

	record EmployeeReactivation(int reactivated, int skipped) {
	}
}