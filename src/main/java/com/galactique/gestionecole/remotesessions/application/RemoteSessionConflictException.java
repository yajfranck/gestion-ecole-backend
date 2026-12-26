package com.galactique.gestionecole.remotesessions.application;

public class RemoteSessionConflictException extends RuntimeException {
	private final String code;

	public RemoteSessionConflictException(String code, String message) {
		super(message);
		this.code = code;
	}

	public String code() {
		return code;
	}
}
