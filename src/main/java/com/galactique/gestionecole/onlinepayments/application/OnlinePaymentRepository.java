package com.galactique.gestionecole.onlinepayments.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.galactique.gestionecole.onlinepayments.application.OnlinePayment.Status;

public interface OnlinePaymentRepository {
	record Account(UUID id, UUID establishmentId, String encryptedKey, String keyHint, boolean testMode, String createdBy, Instant createdAt) { }

	Optional<Account> findActiveAccount(UUID establishmentId);

	Optional<Account> findAccount(UUID id);

	/** Remplace le compte actif ; {@code null} le retire. */
	void replaceAccount(UUID establishmentId, Account account);

	void insert(OnlinePayment payment, Instant nextCheckAt);

	void attachCheckout(UUID id, String reference, String url);

	Optional<OnlinePayment> find(UUID id);

	Optional<OnlinePayment> lock(UUID id);

	Optional<OnlinePayment> findPending(UUID chargeId);

	List<OnlinePayment> findForStudent(UUID establishmentId, UUID studentId, UUID academicYearId, int limit);

	List<OnlinePayment> findForSchool(UUID establishmentId, Status status, int limit);

	int countToReview(UUID establishmentId);

	List<OnlinePayment> findDue(Instant now, int limit);

	/** Vrai pour un seul appelant : évite deux vérifications simultanées. */
	boolean claim(OnlinePayment payment, Instant now, Instant nextCheckAt);

	void close(UUID id, Status status, String issue, UUID paymentId, Instant at);

	void resolve(UUID id, String actor, String note);
}
