package com.galactique.gestionecole.documents.application;

import java.math.BigDecimal;
import java.time.Instant;

/** Ce que voit la personne qui scanne un document, pour le comparer au papier. {@code amount} est null hors reçu. */
public record DocumentVerification(DocumentType type, Status status, String establishmentName, String establishmentCode,
	String academicYearName, String reference, String studentName, String subject, BigDecimal amount, String currency,
	BigDecimal reversedAmount, Instant recordedAt) {
	public enum Status {
		VALID, PARTIALLY_REVERSED, CANCELLED
	}
}
