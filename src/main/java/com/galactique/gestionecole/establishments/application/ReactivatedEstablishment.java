package com.galactique.gestionecole.establishments.application;

import com.galactique.gestionecole.establishments.domain.Establishment;

public record ReactivatedEstablishment(Establishment establishment, int reactivatedEmployees, int skippedEmployees) {
}
