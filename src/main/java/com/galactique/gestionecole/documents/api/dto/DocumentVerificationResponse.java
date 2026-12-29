package com.galactique.gestionecole.documents.api.dto;

import java.math.BigDecimal;
import java.time.Instant;

import com.galactique.gestionecole.documents.application.DocumentType;
import com.galactique.gestionecole.documents.application.DocumentVerification;

public record DocumentVerificationResponse(DocumentType type, DocumentVerification.Status status, String establishmentName,
	String establishmentCode, String academicYearName, String reference, String studentName, String subject,
	BigDecimal amount, String currency, BigDecimal reversedAmount, Instant recordedAt) {
	public static DocumentVerificationResponse from(DocumentVerification value) {
		return new DocumentVerificationResponse(value.type(), value.status(), value.establishmentName(), value.establishmentCode(),
			value.academicYearName(), value.reference(), value.studentName(), value.subject(), value.amount(), value.currency(),
			value.reversedAmount(), value.recordedAt());
	}
}
