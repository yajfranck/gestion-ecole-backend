package com.galactique.gestionecole.shared;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/** Notes et coefficients affichés avec une virgule : 12,5 ; 20. */
public final class DisplayGrade {
	private DisplayGrade() { }

	public static String format(BigDecimal value) {
		return value == null ? "—" : new DecimalFormat("0.##", DecimalFormatSymbols.getInstance(Locale.FRANCE)).format(value);
	}
}
