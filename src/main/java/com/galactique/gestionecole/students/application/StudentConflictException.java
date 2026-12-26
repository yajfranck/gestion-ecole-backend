package com.galactique.gestionecole.students.application;

public class StudentConflictException extends RuntimeException {
	private final String code;

	public StudentConflictException() {
		this(null, "Student number already exists in this establishment");
	}

	/** {@code code} est un identifiant stable pour les clients, nul si le conflit n'en a pas. */
	public StudentConflictException(String code, String message) {
		super(message);
		this.code = code;
	}

	public String code() {
		return code;
	}
}
