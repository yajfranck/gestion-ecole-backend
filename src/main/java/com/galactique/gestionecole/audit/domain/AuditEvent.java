package com.galactique.gestionecole.audit.domain;

import java.time.Instant;
import java.util.UUID;

/** Trace technique d'une écriture : jamais de corps, de montant, de jeton ni de valeur saisie. */
public record AuditEvent(UUID id, Instant occurredAt, UUID establishmentId, String establishmentName, String actor,
	String action, String method, String route, String resourceId, int status, AuditOutcome outcome, String requestId) {
}
