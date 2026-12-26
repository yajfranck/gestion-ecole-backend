package com.galactique.gestionecole.campuses.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateCampusRequest(@NotBlank @Size(max = 40) String code, @NotBlank @Size(max = 100) String name,
	@Size(max = 255) String address, @Size(max = 100) String city, @Size(max = 40) String phone) {
}
