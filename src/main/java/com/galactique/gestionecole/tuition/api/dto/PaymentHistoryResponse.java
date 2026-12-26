package com.galactique.gestionecole.tuition.api.dto;

import java.math.BigDecimal;
import java.util.List;

import com.galactique.gestionecole.shared.api.dto.PageResponse;
import com.galactique.gestionecole.tuition.application.TuitionApplicationService.PaymentHistory;
import com.galactique.gestionecole.tuition.domain.PaymentHistoryRepository.Entry;

/** Page de versements ; les totaux portent sur tout le résultat filtré, pas sur la page. */
public record PaymentHistoryResponse(List<Entry> content, int page, boolean first, boolean last,
	long totalElements, int totalPages, List<Total> totals) {
	public record Total(String currency, BigDecimal received, BigDecimal reversed) { }

	public static PaymentHistoryResponse from(PaymentHistory result) {
		var page = PageResponse.of(result.content(), result.page(), result.size(), result.totalElements());
		return new PaymentHistoryResponse(page.content(), page.page(), page.first(), page.last(), page.totalElements(),
			page.totalPages(), result.totals().stream()
				.map(total -> new Total(total.currency(), total.received(), total.reversed())).toList());
	}
}
