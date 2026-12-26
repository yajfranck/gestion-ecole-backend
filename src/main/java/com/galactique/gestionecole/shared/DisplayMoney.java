package com.galactique.gestionecole.shared;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Locale;

/** Écriture des montants destinés à être lus (PDF, messages). Les API et les exports CSV gardent le code ISO. */
public final class DisplayMoney {
	private DisplayMoney() {
	}

	/** Les deux francs CFA, XAF et XOF, portent le même nom usuel. */
	public static String currency(String code) {
		return isCfaFranc(code) ? "FCFA" : code == null ? "" : code;
	}

	/** {@code 50 000 FCFA} : le franc CFA n'a pas de subdivision, ses décimales n'apparaissent que si elles existent. */
	public static String format(BigDecimal amount, String code) {
		return (number(amount, code) + " " + currency(code)).strip();
	}

	public static String number(BigDecimal amount, String code) {
		var format = NumberFormat.getNumberInstance(Locale.FRANCE);
		boolean whole = isCfaFranc(code) && amount.stripTrailingZeros().scale() <= 0;
		format.setMinimumFractionDigits(whole ? 0 : 2);
		format.setMaximumFractionDigits(2);
		return format.format(amount);
	}

	private static boolean isCfaFranc(String code) {
		return "XAF".equals(code) || "XOF".equals(code);
	}
}
