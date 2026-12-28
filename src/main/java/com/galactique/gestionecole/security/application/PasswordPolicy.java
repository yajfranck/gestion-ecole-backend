package com.galactique.gestionecole.security.application;

import java.nio.charset.StandardCharsets;

/** BCrypt ignore les octets au-delà du 72e : un mot de passe plus long est refusé plutôt que tronqué. */
public final class PasswordPolicy {
	private static final int MIN_LENGTH = 12;
	private static final int MAX_BCRYPT_BYTES = 72;

	private PasswordPolicy() {
	}

	public static void require(String password) {
		if (password == null || password.isBlank() || password.length() < MIN_LENGTH
			|| password.getBytes(StandardCharsets.UTF_8).length > MAX_BCRYPT_BYTES) {
			throw new InvalidNewPasswordException("New password must contain at least 12 characters and at most 72 UTF-8 bytes");
		}
	}
}
