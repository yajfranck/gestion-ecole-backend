package com.galactique.gestionecole.security.domain;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface PasswordResetRepository {
	int countSince(UUID userAccountId, Instant since);

	void save(PasswordReset reset);

	Optional<PasswordReset> findByTokenHashForUpdate(String tokenHash);

	/** Rend inutilisables tous les liens en cours du compte. */
	void consumeAll(UUID userAccountId, Instant at);

	void delete(UUID id);

	void deleteExpiredBefore(Instant limit);
}
