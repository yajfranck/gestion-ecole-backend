package com.galactique.gestionecole.admissions.api.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ParentRegistrationRequest(@NotBlank @Size(max = 100) String firstName, @NotBlank @Size(max = 100) String lastName,
	@NotBlank @Email @Size(max = 100) String email,
	@NotBlank @Size(max = 40) @Pattern(regexp = PHONE) String phone) {
	/** De 8 à 15 chiffres, indicatif et séparateurs courants acceptés. */
	private static final String PHONE = "\\s*\\+?(?:[ ().-]*[0-9]){8,15}\\s*";
}
