package com.galactique.gestionecole.studentimports.application;

/** Fichier refusé dès le dépôt : il n’est pas lisible comme liste d’élèves. */
public class InvalidStudentImportFileException extends RuntimeException {
	public InvalidStudentImportFileException(String message) {
		super(message);
	}
}
