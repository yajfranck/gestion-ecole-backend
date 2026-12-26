package com.galactique.gestionecole.subscriptions.application;

public class SubscriptionConflictException extends RuntimeException {
	private final String code;

	public SubscriptionConflictException(String code, String message) {
		super(message);
		this.code = code;
	}

	public String code() {
		return code;
	}
}
