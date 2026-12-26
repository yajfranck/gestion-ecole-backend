package com.galactique.gestionecole.audit.api.controller;

import java.time.LocalDate;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.galactique.gestionecole.audit.api.dto.AuditEventPageResponse;
import com.galactique.gestionecole.audit.application.AuditEventService;
import com.galactique.gestionecole.audit.application.AuditEventService.Filters;
import com.galactique.gestionecole.audit.domain.AuditEventPage;
import com.galactique.gestionecole.audit.domain.AuditOutcome;

@RestController
public class AuditEventController {
	private final AuditEventService events;

	public AuditEventController(AuditEventService events) {
		this.events = events;
	}

	/** Retourne le journal d'un établissement, du plus récent au plus ancien. */
	@GetMapping("/api/v1/establishments/{establishmentId}/audit-events")
	@PreAuthorize("hasAuthority('can_audit_event_read')")
	public AuditEventPageResponse getEstablishmentEvents(@PathVariable UUID establishmentId,
		@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
		@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
		@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
		@RequestParam(required = false) String actor, @RequestParam(required = false) String action,
		@RequestParam(required = false) AuditOutcome outcome, Authentication authentication) {
		return response(events.findForEstablishment(establishmentId,
			new Filters(from, to, actor, action, outcome, page, size), authentication.getName()));
	}

	/** Retourne le journal de toute la plateforme, connexions comprises. */
	@GetMapping("/api/v1/admin/audit-events")
	@PreAuthorize("hasAuthority('can_platform_audit_event_read')")
	public AuditEventPageResponse getPlatformEvents(@RequestParam(required = false) UUID establishmentId,
		@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
		@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
		@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
		@RequestParam(required = false) String actor, @RequestParam(required = false) String action,
		@RequestParam(required = false) AuditOutcome outcome, Authentication authentication) {
		return response(events.findForPlatform(establishmentId,
			new Filters(from, to, actor, action, outcome, page, size), authentication.getName()));
	}

	private AuditEventPageResponse response(AuditEventPage page) {
		return AuditEventPageResponse.from(page, events.timeZone());
	}
}
