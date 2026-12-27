package com.galactique.gestionecole.admissions.api.dto;

import java.util.List;
import java.util.UUID;

import com.galactique.gestionecole.schoolclasses.domain.SchoolClass;

/** Classe que le parent peut demander. */
public record AdmissionClassResponse(UUID id, String name, String series) {
	public static List<AdmissionClassResponse> from(List<SchoolClass> classes) {
		return classes.stream().map(item -> new AdmissionClassResponse(item.id(), item.name(), item.series())).toList();
	}
}
