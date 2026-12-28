package com.galactique.gestionecole.security.infrastructure.api.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record PasswordResetRequest(@NotBlank @Email @Size(max = 254) String email) {
	@Override
	public String toString() {
		return "PasswordResetRequest[masked]";
	}
}
