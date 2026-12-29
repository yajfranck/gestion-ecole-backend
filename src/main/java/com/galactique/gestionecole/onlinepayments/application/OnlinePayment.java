package com.galactique.gestionecole.onlinepayments.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * {@code TO_REVIEW} : le parent a été débité, mais l'école n'a pas pu inscrire le versement ({@code issue} dit pourquoi).
 * {@code RESOLVED} : l'école a traité ce cas elle-même et l'a expliqué.
 */
public record OnlinePayment(UUID id, UUID establishmentId, UUID academicYearId, UUID studentId, UUID chargeId, UUID accountId, String feeName,
	BigDecimal amount, String currency, String methodCode, Status status, String providerReference, String authorizationUrl, String issue,
	UUID paymentId, String requestedBy, Instant createdAt, Instant checkedAt, Instant completedAt, String resolvedBy, String resolutionNote) {
	public enum Status { PENDING, RECORDED, TO_REVIEW, RESOLVED, FAILED, CANCELED, EXPIRED }
}
