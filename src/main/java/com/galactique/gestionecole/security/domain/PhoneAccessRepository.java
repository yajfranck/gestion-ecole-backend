package com.galactique.gestionecole.security.domain;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface PhoneAccessRepository {
	enum Purpose { LOGIN, LINK }

	record Code(UUID id, UUID accountId, String hash, int attempts, Instant expiresAt) { }

	Optional<UUID> findAccount(String phone);
	Optional<String> findPhone(UUID accountId);
	/** Remplace le numéro du compte. */
	void grant(UUID accountId, String phone, Instant at);
	void revoke(UUID accountId);
	int countCodes(String phone, Instant since);
	int countCodes(Instant since);
	void saveCode(UUID id, UUID accountId, String phone, Purpose purpose, String hash, Instant createdAt, Instant expiresAt);
	void deleteCode(UUID id);
	/** Dernier code envoyé et pas encore utilisé, verrouillé pour compter les essais sans en perdre. */
	Optional<Code> lockLatest(String phone, Purpose purpose);
	void recordAttempt(UUID codeId, boolean used);
	void deleteCodesBefore(Instant at);
}
