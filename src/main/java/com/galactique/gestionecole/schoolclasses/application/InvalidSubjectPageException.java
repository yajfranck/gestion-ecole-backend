package com.galactique.gestionecole.schoolclasses.application;

public class InvalidSubjectPageException extends RuntimeException {
	public InvalidSubjectPageException() {
		super("page must be at least 0, size between 1 and 100 and search at most 100 characters");
	}
}
