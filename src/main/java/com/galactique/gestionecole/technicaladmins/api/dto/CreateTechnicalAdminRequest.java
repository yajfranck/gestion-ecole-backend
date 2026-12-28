package com.galactique.gestionecole.technicaladmins.api.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** L'adresse devient l'identifiant de connexion, limité à 100 caractères. */
public record CreateTechnicalAdminRequest(@NotBlank @Size(max = 100) String firstName, @NotBlank @Size(max = 100) String lastName,
	@NotBlank @Email @Size(max = 100) String email) {
}
