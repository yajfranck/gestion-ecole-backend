package com.galactique.gestionecole.security.application;

public interface PasswordResetMailer {
	void sendResetLink(String email, String token);
}
