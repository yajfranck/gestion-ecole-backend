package com.galactique.gestionecole.certificates.application;

import java.time.LocalDate;

/**
 * {@code dateOfBirth}, {@code classroomName} et {@code establishmentCity} sont null lorsqu’ils ne sont pas connus.
 * {@code signatureInitials} remplace la signature manuscrite sur le certificat envoyé ; null laisse l’emplacement vide.
 * {@code issueMentionShown} imprime « Fait le … à … », réservé au certificat envoyé par e-mail.
 */
public record EnrollmentCertificateDocument(String establishmentName, String establishmentCode,
	String establishmentCity, String academicYearName,
	LocalDate yearStartsOn, LocalDate yearEndsOn, String studentFirstName, String studentLastName, String studentNumber,
	LocalDate dateOfBirth, String className, String classroomName, LocalDate issuedOn,
	boolean issueMentionShown, String signatureInitials) {
	/** Une année terminée est attestée au passé. */
	public boolean yearIsOver() {
		return issuedOn.isAfter(yearEndsOn);
	}
}
