package com.galactique.gestionecole.security.application;

public class InvalidPasswordResetException extends RuntimeException {
	public InvalidPasswordResetException() {
		super("Password reset link is invalid, expired, or already used");
	}
}
