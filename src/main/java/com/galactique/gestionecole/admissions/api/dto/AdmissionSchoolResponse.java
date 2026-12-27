package com.galactique.gestionecole.admissions.api.dto;

import java.util.List;
import java.util.UUID;

import com.galactique.gestionecole.admissions.domain.AdmissionRepository.School;
import com.galactique.gestionecole.establishments.domain.EstablishmentType;

public record AdmissionSchoolResponse(UUID id, String name, String city, List<EstablishmentType> types) {
	public static AdmissionSchoolResponse from(School school) {
		return new AdmissionSchoolResponse(school.id(), school.name(), school.city(), school.types().stream().sorted().toList());
	}
}
