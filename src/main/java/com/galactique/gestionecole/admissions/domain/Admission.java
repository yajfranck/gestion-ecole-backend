package com.galactique.gestionecole.admissions.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import com.galactique.gestionecole.guardians.domain.GuardianRelationship;

/** Demande d'admission d'un enfant dans une école. */
public record Admission(UUID id, UUID establishmentId, String establishmentName, UUID guardianId, String guardianFirstName,
	String guardianLastName, String guardianEmail, Details details, AdmissionStatus status, String schoolMessage,
	UUID studentId, Instant createdAt, Instant submittedAt, Instant decidedAt) {

	/** Partie saisie par le parent. */
	public record Details(String childFirstName, String childLastName, LocalDate childDateOfBirth, String requestedLevel,
		GuardianRelationship relationship, String phone, String message) { }
}
