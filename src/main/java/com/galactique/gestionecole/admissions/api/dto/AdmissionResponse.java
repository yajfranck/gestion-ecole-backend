package com.galactique.gestionecole.admissions.api.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import com.galactique.gestionecole.admissions.domain.Admission;
import com.galactique.gestionecole.admissions.domain.AdmissionStatus;
import com.galactique.gestionecole.guardians.domain.GuardianRelationship;

public record AdmissionResponse(UUID id, UUID establishmentId, String establishmentName, AdmissionStatus status, String childFirstName,
	String childLastName, LocalDate childDateOfBirth, UUID requestedClassId, String requestedLevel, String guardianName,
	String guardianEmail, GuardianRelationship relationship, String phone, String message, String schoolMessage, UUID studentId, Instant createdAt,
	Instant submittedAt, Instant decidedAt) {
	public static AdmissionResponse from(Admission item) {
		var details = item.details();
		return new AdmissionResponse(item.id(), item.establishmentId(), item.establishmentName(), item.status(), details.childFirstName(),
			details.childLastName(), details.childDateOfBirth(), details.requestedClassId(), details.requestedLevel(),
			item.guardianFirstName() + " " + item.guardianLastName(),
			item.guardianEmail(), details.relationship(), details.phone(), details.message(), item.schoolMessage(), item.studentId(),
			item.createdAt(), item.submittedAt(), item.decidedAt());
	}
}
