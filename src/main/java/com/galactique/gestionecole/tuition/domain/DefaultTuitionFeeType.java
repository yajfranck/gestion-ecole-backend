package com.galactique.gestionecole.tuition.domain;

import java.util.Arrays;

public enum DefaultTuitionFeeType {
	PRE_REGISTRATION("PREINSCRIPTION", "Préinscription"),
	REGISTRATION("INSCRIPTION", "Inscription"),
	TUITION("SCOLARITE", "Scolarité"),
	EXAM("EXAMEN", "Frais d’examen"),
	APPLICATION("DOSSIER", "Frais de dossier"),
	OTHER("AUTRES", "Autres");

	private final String code;
	private final String label;

	DefaultTuitionFeeType(String code, String label) {
		this.code = code;
		this.label = label;
	}

	public String code() { return code; }
	public String label() { return label; }

	public static boolean isReserved(String code, String label) {
		return Arrays.stream(values()).anyMatch(type -> type.code.equalsIgnoreCase(code)
			|| type.label.equalsIgnoreCase(label));
	}
}
