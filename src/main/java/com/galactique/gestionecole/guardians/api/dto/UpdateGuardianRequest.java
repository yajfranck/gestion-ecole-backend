package com.galactique.gestionecole.guardians.api.dto;

import com.galactique.gestionecole.guardians.domain.GuardianRelationship;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UpdateGuardianRequest(
	@Size(max = 100) @Pattern(regexp = NOT_BLANK) String firstName,
	@Size(max = 100) @Pattern(regexp = NOT_BLANK) String lastName,
	@Size(min = 1, max = 254) @Email String email,
	@Size(max = 40) String phone,
	@Size(max = 254) String postalAddress,
	GuardianRelationship relationship) {
	/** Contrairement à {@code @NotBlank}, accepte une valeur absente. */
	private static final String NOT_BLANK = "(?s).*\\S.*";

	@AssertTrue(message = "At least one guardian field must be provided")
	public boolean isChangeProvided() {
		return firstName != null || lastName != null || email != null || phone != null || postalAddress != null
			|| relationship != null;
	}
}
