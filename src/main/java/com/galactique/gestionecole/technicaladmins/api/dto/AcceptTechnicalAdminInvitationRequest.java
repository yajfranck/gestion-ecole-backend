package com.galactique.gestionecole.technicaladmins.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AcceptTechnicalAdminInvitationRequest(@NotBlank @Size(max = 100) String token,
	@NotBlank @Size(max = 72) String password) {
	@Override
	public String toString() {
		return "AcceptTechnicalAdminInvitationRequest[masked]";
	}
}
