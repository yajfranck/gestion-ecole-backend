package com.galactique.gestionecole.studentimports.domain;

/** {@code line} est le numéro de ligne dans le fichier ; {@code column} vaut null si l’erreur concerne toute la ligne. */
public record StudentImportError(int line, String column, Code code, String message) {
	/**
	 * CLASSROOM_REQUIRED, CLASS_WITHOUT_CLASSROOM et CLASSROOM_FULL ne sont plus produits : une salle manquante ne
	 * bloque plus l’import. Ils restent lisibles dans les imports antérieurs.
	 */
	public enum Code {
		REQUIRED, INVALID_VALUE, TOO_MANY_COLUMNS, UNKNOWN_CLASS, AMBIGUOUS_CLASS, CLASSROOM_REQUIRED,
		CLASS_WITHOUT_CLASSROOM, CLASSROOM_FULL, DUPLICATE_IN_FILE, STUDENT_ALREADY_EXISTS, GUARDIAN_CONFLICT,
		PAYMENT_PLAN_CONFLICT
	}
}
