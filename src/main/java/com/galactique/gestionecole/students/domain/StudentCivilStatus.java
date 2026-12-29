package com.galactique.gestionecole.students.domain;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Identité officielle, distincte du numéro interne de l'école. Chaque valeur est null tant qu'elle n'est pas connue.
 * Le format exact du matricule national n'étant pas publié, seuls ses caractères et sa longueur sont contrôlés.
 */
public record StudentCivilStatus(StudentGender gender, String placeOfBirth, String nationalStudentNumber) {
	public static final StudentCivilStatus UNKNOWN = new StudentCivilStatus(null, null, null);
	public static final int MAX_PLACE_LENGTH = 150;
	public static final int MAX_NATIONAL_NUMBER_LENGTH = 30;
	private static final Pattern NATIONAL_NUMBER = Pattern.compile("[A-Z0-9][A-Z0-9/-]*");

	public StudentCivilStatus {
		placeOfBirth = placeOfBirth == null || placeOfBirth.isBlank() ? null : placeOfBirth.strip();
		if (placeOfBirth != null && placeOfBirth.length() > MAX_PLACE_LENGTH) {
			throw new IllegalArgumentException("Place of birth must contain at most " + MAX_PLACE_LENGTH + " characters");
		}
		nationalStudentNumber = normalizeNationalNumber(nationalStudentNumber);
		if (nationalStudentNumber != null && !isValidNationalNumber(nationalStudentNumber)) {
			throw new IllegalArgumentException("National student number is invalid");
		}
	}

	/** Les espaces de présentation sont retirés, pour qu'un même matricule ne soit pas enregistré deux fois. */
	public static String normalizeNationalNumber(String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		return value.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
	}

	public static boolean isValidNationalNumber(String value) {
		String normalized = normalizeNationalNumber(value);
		return normalized != null && normalized.length() <= MAX_NATIONAL_NUMBER_LENGTH
			&& NATIONAL_NUMBER.matcher(normalized).matches();
	}

	/** Une valeur null conserve l'actuelle ; une chaîne blanche l'efface. */
	public StudentCivilStatus merge(StudentGender gender, String placeOfBirth, String nationalStudentNumber) {
		return new StudentCivilStatus(gender == null ? this.gender : gender,
			placeOfBirth == null ? this.placeOfBirth : placeOfBirth,
			nationalStudentNumber == null ? this.nationalStudentNumber : nationalStudentNumber);
	}
}
