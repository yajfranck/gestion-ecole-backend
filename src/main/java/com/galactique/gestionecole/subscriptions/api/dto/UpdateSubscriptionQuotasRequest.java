package com.galactique.gestionecole.subscriptions.api.dto;

import jakarta.validation.constraints.PositiveOrZero;

/** Remplace les trois limites ; une valeur absente ou nulle est illimitée. */
public record UpdateSubscriptionQuotasRequest(@PositiveOrZero Integer maxActiveStudents, @PositiveOrZero Integer maxStaff,
	@PositiveOrZero Integer maxCampuses) {
}
