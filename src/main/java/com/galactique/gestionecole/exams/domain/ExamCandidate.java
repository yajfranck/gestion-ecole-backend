package com.galactique.gestionecole.exams.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public record ExamCandidate(UUID id, Student student, Set<UUID> receivedDocumentIds, Details details, List<Fee> fees) {
	/** Identité lue dans la fiche élève : la liste envoyée à l'administration suit donc toute correction. */
	public record Student(UUID id, String studentNumber, String nationalStudentNumber, String firstName, String lastName, String gender,
		LocalDate dateOfBirth, String placeOfBirth, String className, String classroomName, boolean activeEnrollment) { }

	public record Details(String candidateNumber, String center, String series, LocalDate submittedOn, ExamResult result, String mention) { }

	/** Frais du type « Frais d'examen » facturés à l'élève pour l'année, par devise. */
	public record Fee(String currency, BigDecimal billed, BigDecimal paid) { }
}
