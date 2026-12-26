package com.galactique.gestionecole.schoolclasses.application;

public class SchoolCatalogConflictException extends RuntimeException {
	public SchoolCatalogConflictException() {
		this("School catalog code or association already exists");
	}

	public SchoolCatalogConflictException(String message) {
		super(message);
	}
}
