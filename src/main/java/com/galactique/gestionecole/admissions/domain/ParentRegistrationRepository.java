package com.galactique.gestionecole.admissions.domain;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface ParentRegistrationRepository {
	int countSince(Instant since);

	int countSince(String email, Instant since);

	void save(ParentRegistration registration);

	Optional<ParentRegistration> findByTokenHashForUpdate(String tokenHash);

	/** Confirme l'inscription et neutralise les autres liens envoyés à la même adresse. */
	void confirm(UUID id, String email, Instant at);

	void delete(UUID id);

	void deleteExpiredBefore(Instant limit);
}
