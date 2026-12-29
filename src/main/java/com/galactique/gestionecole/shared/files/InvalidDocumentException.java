package com.galactique.gestionecole.shared.files;

public class InvalidDocumentException extends RuntimeException {
	public InvalidDocumentException() {
		super("The file must be a valid PDF, PNG, JPEG or WebP within the size limit");
	}
}
