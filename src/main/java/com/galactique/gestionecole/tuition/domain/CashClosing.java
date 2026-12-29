package com.galactique.gestionecole.tuition.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Clôture d'une caisse : montants attendus et comptés par moyen de paiement et par devise. */
public record CashClosing(UUID id, UUID establishmentId, String cashier, Instant periodStart, Instant closedAt, String comment,
	String verifiedBy, Instant verifiedAt, String verificationComment, List<Line> lines) {
	public static final String CASH = "CASH";

	public CashClosing {
		lines = List.copyOf(lines);
	}

	/** {@code returned} regroupe annulations et remboursements, en valeur positive. */
	public record Line(String paymentMethodCode, String paymentMethodName, String currency, BigDecimal openingFloat,
		BigDecimal received, BigDecimal returned, BigDecimal counted) {
		public BigDecimal expected() { return openingFloat.add(received).subtract(returned); }

		public BigDecimal difference() { return counted.subtract(expected()); }
	}

	/** Mouvement pas encore clôturé ; négatif quand l'argent est rendu. */
	public record Operation(UUID id, String paymentMethodCode, String currency, BigDecimal amount) { }
}
