package com.galactique.gestionecole.studentimports.application;

import java.util.Arrays;
import java.util.Optional;

public enum StudentImportColumn {
	STUDENT_LAST_NAME("nom_eleve", true, 100),
	STUDENT_FIRST_NAME("prenom_eleve", true, 100),
	DATE_OF_BIRTH("date_naissance", false, 10),
	GENDER("sexe", false, 10),
	PLACE_OF_BIRTH("lieu_naissance", false, 150),
	NATIONAL_STUDENT_NUMBER("matricule_national", false, 40),
	SCHOOL_CLASS("classe", true, 220),
	GUARDIAN_LAST_NAME("nom_tuteur", true, 100),
	GUARDIAN_FIRST_NAME("prenom_tuteur", true, 100),
	GUARDIAN_RELATIONSHIP("type_tuteur", false, 40),
	GUARDIAN_EMAIL("email_tuteur", false, 254);

	private final String header;
	private final boolean required;
	private final int maxLength;

	StudentImportColumn(String header, boolean required, int maxLength) {
		this.header = header;
		this.required = required;
		this.maxLength = maxLength;
	}

	public String header() { return header; }
	public boolean required() { return required; }
	public int maxLength() { return maxLength; }

	/** Tolère les accents, la casse, les espaces et les tirets : « Prénom élève » désigne {@code prenom_eleve}. */
	static Optional<StudentImportColumn> fromHeader(String header) {
		String normalized = ImportText.normalize(header).replace(' ', '_');
		return Arrays.stream(values()).filter(column -> column.header.equals(normalized)).findFirst();
	}
}
