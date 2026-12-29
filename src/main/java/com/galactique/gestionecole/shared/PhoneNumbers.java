package com.galactique.gestionecole.shared;

import java.util.Optional;

/** Numéros au format international E.164. Un numéro à 9 chiffres commençant par 6 est un mobile camerounais. */
public final class PhoneNumbers {
	private static final String CAMEROON = "+237";

	private PhoneNumbers() { }

	/** Numéro mobile utilisable pour un SMS, ou vide si la saisie est inexploitable. */
	public static Optional<String> mobile(String input) {
		if (input == null) {
			return Optional.empty();
		}
		String value = input.replaceAll("[\\s.()\\-\\u00A0]", "");
		if (value.startsWith("00")) {
			value = "+" + value.substring(2);
		} else if (value.matches("6\\d{8}")) {
			value = CAMEROON + value;
		} else if (value.matches("2376\\d{8}")) {
			value = "+" + value;
		}
		boolean valid = value.startsWith(CAMEROON) ? value.matches("\\+2376\\d{8}") : value.matches("\\+[1-9]\\d{7,14}");
		return valid ? Optional.of(value) : Optional.empty();
	}
}
