package com.galactique.gestionecole.campuses.api.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Un champ absent ou nul reste inchangé ; un texte vide efface l'adresse, la ville ou le téléphone. */
public record UpdateCampusRequest(@Pattern(regexp = "(?sU).*\\S.*") @Size(max = 40) String code,
	@Pattern(regexp = "(?sU).*\\S.*") @Size(max = 100) String name,
	@Size(max = 255) String address, @Size(max = 100) String city, @Size(max = 40) String phone) {
}
