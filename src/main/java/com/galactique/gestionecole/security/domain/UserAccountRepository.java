package com.galactique.gestionecole.security.domain;

import java.util.Optional;
import java.util.UUID;

public interface UserAccountRepository {
	Optional<UserAccount> findById(UUID id);

	Optional<UserAccount> findByUsername(String username);
}