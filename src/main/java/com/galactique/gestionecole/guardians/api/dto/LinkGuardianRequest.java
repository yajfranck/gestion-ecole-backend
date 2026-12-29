package com.galactique.gestionecole.guardians.api.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LinkGuardianRequest(
	@NotBlank @Size(max = 100) String firstName,
	@NotBlank @Size(max = 100) String lastName,
	@Email @Size(max = 254) String email, @Size(max=40) String phone, @Size(max=254) String postalAddress,
    com.galactique.gestionecole.guardians.domain.GuardianRelationship relationship) {
	/** Sans e-mail, le téléphone identifie le tuteur. */
	@jakarta.validation.constraints.AssertTrue
	boolean isReachable() { return email != null && !email.isBlank() || com.galactique.gestionecole.shared.PhoneNumbers.mobile(phone).isPresent(); }
}
