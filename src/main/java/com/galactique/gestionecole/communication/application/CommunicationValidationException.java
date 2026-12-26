package com.galactique.gestionecole.communication.application;

/** Le message nomme le champ en cause, jamais son contenu. */
public class CommunicationValidationException extends RuntimeException {
	public CommunicationValidationException(String message) {
		super(message);
	}
}
