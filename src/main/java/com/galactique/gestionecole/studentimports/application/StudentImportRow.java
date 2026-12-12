package com.galactique.gestionecole.studentimports.application;

import java.util.EnumMap;
import java.util.Map;

/** Ligne brute du fichier : valeurs nettoyées, null si la cellule est vide ou la colonne facultative absente. */
public record StudentImportRow(int line, Map<StudentImportColumn, String> values, boolean tooManyColumns) {
	public StudentImportRow {
		values = values.isEmpty() ? Map.of() : new EnumMap<>(values);
	}

	public String get(StudentImportColumn column) {
		return values.get(column);
	}

	/** Évite de recopier des données personnelles dans un log. */
	@Override
	public String toString() {
		return "StudentImportRow[line=" + line + "]";
	}
}
