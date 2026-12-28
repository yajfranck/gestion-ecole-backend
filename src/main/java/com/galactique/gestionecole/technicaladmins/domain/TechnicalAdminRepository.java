package com.galactique.gestionecole.technicaladmins.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TechnicalAdminRepository {
	List<TechnicalAdmin> findAll();

	Optional<TechnicalAdmin> findByEmail(String email);

	Optional<TechnicalAdmin> findByIdForUpdate(UUID id);

	Optional<TechnicalAdmin> findByTokenHashForUpdate(String tokenHash);

	void save(TechnicalAdmin admin);

	void setInvitation(UUID id, String tokenHash, Instant expiresAt);

	/** Rétablit l'invitation précédente, sauf si une autre a remplacé {@code failedTokenHash} entre-temps. */
	void restoreInvitation(UUID id, String failedTokenHash, String previousTokenHash, Instant previousExpiresAt);

	/** Rattache le compte et consomme l'invitation. */
	void activate(UUID id, UUID userAccountId);

	void setEnabled(UUID id, boolean enabled);
}
