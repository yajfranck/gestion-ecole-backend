package com.galactique.gestionecole.audit.domain;

import java.time.Instant;
import java.util.UUID;

/** Filtres facultatifs ; {@code to} est exclu. */
public record AuditEventQuery(UUID establishmentId, Instant from, Instant to, String actor, String action,
	AuditOutcome outcome, int page, int size) {
}
