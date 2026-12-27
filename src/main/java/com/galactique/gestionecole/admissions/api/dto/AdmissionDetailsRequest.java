package com.galactique.gestionecole.admissions.api.dto;

import java.time.LocalDate;
import java.util.UUID;

import com.galactique.gestionecole.admissions.domain.Admission;
import com.galactique.gestionecole.guardians.domain.GuardianRelationship;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;

public record AdmissionDetailsRequest(@NotBlank @Size(max = 100) String childFirstName, @NotBlank @Size(max = 100) String childLastName,
	@NotNull @PastOrPresent LocalDate childDateOfBirth, @NotNull UUID requestedClassId,
	@NotNull GuardianRelationship relationship, @NotBlank @Size(max = 40) String phone, @Size(max = 2000) String message) {
	public Admission.Details toDetails() {
		return new Admission.Details(childFirstName.strip(), childLastName.strip(), childDateOfBirth, requestedClassId, null, relationship,
			phone.strip(), message == null || message.isBlank() ? null : message.strip());
	}
}
