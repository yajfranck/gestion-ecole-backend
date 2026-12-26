package com.galactique.gestionecole.communication.application;

public class CommunicationConflictException extends RuntimeException {
	private final String code;

	public CommunicationConflictException(String code, String message) {
		super(message);
		this.code = code;
	}

	public String code() {
		return code;
	}
}
