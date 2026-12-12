package com.galactique.gestionecole.establishments.api.dto;

import java.util.Set;

import com.galactique.gestionecole.establishments.domain.EstablishmentType;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record OnboardEstablishmentRequest(
	@NotBlank @Size(max = 40) String code,
	@NotBlank @Size(max = 200) String name,
	@Size(max = 100) String city,
	@NotEmpty Set<EstablishmentType> types,
	@NotNull @Valid EstablishmentAdministratorRequest administrator) {
}