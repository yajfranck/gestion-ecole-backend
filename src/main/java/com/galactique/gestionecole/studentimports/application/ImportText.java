package com.galactique.gestionecole.studentimports.application;

import java.text.Normalizer;
import java.util.Locale;

final class ImportText {
	private ImportText() {
	}

	/** Forme de comparaison : sans accents, en minuscules, séparateurs réduits à une espace. */
	static String normalize(String value) {
		return Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT)
			.replace("œ", "oe").replaceAll("[\\s\\u00A0_'’-]+", " ").strip();
	}
}
