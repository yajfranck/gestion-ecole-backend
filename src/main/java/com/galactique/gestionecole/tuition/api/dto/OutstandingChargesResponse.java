package com.galactique.gestionecole.tuition.api.dto;

import java.math.BigDecimal;
import java.util.List;

import com.galactique.gestionecole.shared.api.dto.PageResponse;
import com.galactique.gestionecole.tuition.application.TuitionApplicationService.OutstandingCharges;

/** Page de créances non soldées ; les totaux portent sur tout le résultat filtré, pas sur la page. */
public record OutstandingChargesResponse(List<StudentFeeChargeResponse> content, int page, boolean first, boolean last,
	long totalElements, int totalPages, List<Total> totals) {
	public record Total(String currency, BigDecimal balance, BigDecimal overdueBalance) { }

	public static OutstandingChargesResponse from(OutstandingCharges result) {
		var page = PageResponse.of(result.content().stream().map(StudentFeeChargeResponse::from).toList(),
			result.page(), result.size(), result.totalElements());
		return new OutstandingChargesResponse(page.content(), page.page(), page.first(), page.last(), page.totalElements(),
			page.totalPages(), result.totals().stream()
				.map(total -> new Total(total.currency(), total.balance(), total.overdueBalance())).toList());
	}
}
