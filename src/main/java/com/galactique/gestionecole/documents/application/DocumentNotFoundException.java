package com.galactique.gestionecole.documents.application;

public class DocumentNotFoundException extends RuntimeException {
	public DocumentNotFoundException() {
		super("Document not found");
	}
}
