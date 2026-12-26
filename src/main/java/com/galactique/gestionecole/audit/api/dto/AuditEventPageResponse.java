package com.galactique.gestionecole.audit.api.dto;

import java.time.ZoneId;
import java.util.List;

import com.galactique.gestionecole.audit.domain.AuditEventPage;
import com.galactique.gestionecole.shared.api.dto.PageResponse;

/** Page du journal ; {@code timeZone} est le fuseau des filtres, à utiliser pour afficher {@code occurredAt}. */
public record AuditEventPageResponse(List<AuditEventResponse> content, int page, boolean first, boolean last,
	long totalElements, int totalPages, String timeZone) {
	public static AuditEventPageResponse from(AuditEventPage events, ZoneId timeZone) {
		var page = PageResponse.of(events.content().stream().map(AuditEventResponse::from).toList(), events.page(),
			events.size(), events.totalElements());
		return new AuditEventPageResponse(page.content(), page.page(), page.first(), page.last(), page.totalElements(),
			page.totalPages(), timeZone.getId());
	}
}
