package com.galactique.gestionecole.security.infrastructure.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ConfirmPasswordResetRequest(@NotBlank @Size(max = 100) String token, @NotBlank @Size(max = 72) String password) {
	@Override
	public String toString() {
		return "ConfirmPasswordResetRequest[masked]";
	}
}
