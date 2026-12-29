package com.galactique.gestionecole.tuition.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.galactique.gestionecole.tuition.application.CashClosingService;
import com.galactique.gestionecole.tuition.domain.CashClosing;

public final class CashClosingDtos {
	private CashClosingDtos() { }

	public record OpenLine(String paymentMethodCode, String paymentMethodName, String currency, BigDecimal received, BigDecimal returned,
		BigDecimal expected) { }

	public record OpenDeskResponse(String cashier, Instant since, int operations, List<OpenLine> lines) {
		public static OpenDeskResponse from(CashClosingService.OpenDesk desk) {
			return new OpenDeskResponse(desk.cashier(), desk.since(), desk.operations(), desk.lines().stream().map(line -> new OpenLine(
				line.paymentMethodCode(), line.paymentMethodName(), line.currency(), line.received(), line.returned(), line.expected())).toList());
		}
	}

	public record CountRequest(@NotNull @Size(max = 40) String paymentMethodCode, @NotNull @Size(max = 3) String currency,
		@NotNull BigDecimal expected, BigDecimal openingFloat, @NotNull BigDecimal counted) { }

	public record CloseRequest(@NotEmpty @Size(max = 100) List<@NotNull @Valid CountRequest> lines, @Size(max = 1000) String comment) {
		public List<CashClosingService.Count> toCounts() {
			return lines.stream().map(line -> new CashClosingService.Count(line.paymentMethodCode(), line.currency(), line.expected(),
				line.openingFloat(), line.counted())).toList();
		}
	}

	public record VerificationRequest(@Size(max = 1000) String comment) { }

	public record LineResponse(String paymentMethodCode, String paymentMethodName, String currency, BigDecimal openingFloat,
		BigDecimal received, BigDecimal returned, BigDecimal expected, BigDecimal counted, BigDecimal difference) { }

	/** {@code own} : clôture de l'appelant, qu'il ne peut pas contresigner. */
	public record CashClosingResponse(UUID id, boolean own, String cashier, Instant periodStart, Instant closedAt, String comment, String verifiedBy,
		Instant verifiedAt, String verificationComment, List<LineResponse> lines) {
		public static CashClosingResponse from(CashClosing closing, String username) {
			return new CashClosingResponse(closing.id(), closing.cashier().equalsIgnoreCase(username), closing.cashier(), closing.periodStart(), closing.closedAt(), closing.comment(),
				closing.verifiedBy(), closing.verifiedAt(), closing.verificationComment(), closing.lines().stream().map(line -> new LineResponse(
					line.paymentMethodCode(), line.paymentMethodName(), line.currency(), line.openingFloat(), line.received(), line.returned(),
					line.expected(), line.counted(), line.difference())).toList());
		}
	}
}
