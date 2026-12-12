package com.galactique.gestionecole.studentimports.application;

import java.util.List;

import com.galactique.gestionecole.studentimports.domain.StudentImportError;

/** Annule la transaction d’import en conservant toutes les erreurs à présenter. */
class InvalidStudentImportRowsException extends RuntimeException {
	private final transient List<StudentImportError> errors;

	InvalidStudentImportRowsException(List<StudentImportError> errors) {
		super(errors.size() + " invalid student import row value(s)");
		this.errors = List.copyOf(errors);
	}

	List<StudentImportError> errors() {
		return errors;
	}
}
