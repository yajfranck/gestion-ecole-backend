package com.galactique.gestionecole.establishments.domain;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface EstablishmentRepository {
	Establishment save(String code, String name, Set<EstablishmentType> types);

	Establishment update(UUID establishmentId, String code, String name, Set<EstablishmentType> types);

	Optional<Establishment> findById(UUID id);

	Optional<Establishment> findByIdForUpdate(UUID id);

	List<Establishment> findAll();

	Establishment disable(UUID id);
}