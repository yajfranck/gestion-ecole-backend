package com.galactique.gestionecole.certificates.application;

import java.time.LocalDate;

import com.galactique.gestionecole.documents.application.DocumentBranding;
import com.galactique.gestionecole.students.domain.StudentCivilStatus;

/**
 * {@code dateOfBirth}, {@code classroomName} et {@code establishmentCity} sont null lorsqu’ils ne sont pas connus.
 * {@code signatureInitials} remplace la signature manuscrite sur le certificat envoyé ; null laisse l’emplacement vide.
 * {@code repeating} est null tant que l’école ne l’a pas indiqué.
 * {@code issueMentionShown} imprime « Fait le … à … », réservé au certificat envoyé par e-mail.
 */
public record EnrollmentCertificateDocument(String establishmentName, String establishmentCode,
	String establishmentCity, String academicYearName,
	LocalDate yearStartsOn, LocalDate yearEndsOn, String studentFirstName, String studentLastName, String studentNumber,
	LocalDate dateOfBirth, StudentCivilStatus civilStatus, String className, Boolean repeating, String classroomName, LocalDate issuedOn,
	boolean issueMentionShown, String signatureInitials, DocumentBranding branding) {
	/** Une année terminée est attestée au passé. */
	public boolean yearIsOver() {
		return issuedOn.isAfter(yearEndsOn);
	}
}
