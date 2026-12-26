package com.galactique.gestionecole.audit.api.dto;

import java.time.Instant;
import java.util.UUID;

import com.galactique.gestionecole.audit.domain.AuditEvent;
import com.galactique.gestionecole.audit.domain.AuditOutcome;

public record AuditEventResponse(UUID id, Instant occurredAt, UUID establishmentId, String establishmentName,
	String actor, String action, String method, String route, String resourceId, int status, AuditOutcome outcome,
	String requestId) {
	public static AuditEventResponse from(AuditEvent event) {
		return new AuditEventResponse(event.id(), event.occurredAt(), event.establishmentId(), event.establishmentName(),
			event.actor(), event.action(), event.method(), event.route(), event.resourceId(), event.status(),
			event.outcome(), event.requestId());
	}
}
