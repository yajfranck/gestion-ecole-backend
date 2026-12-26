package com.galactique.gestionecole.establishments.domain;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface EstablishmentRepository {
	default Establishment save(String code, String name, Set<EstablishmentType> types) {
		return save(code, name, null, types);
	}

	Establishment save(String code, String name, String city, Set<EstablishmentType> types);

	Establishment update(UUID establishmentId, String code, String name, String city, Set<EstablishmentType> types);

	Optional<Establishment> findById(UUID id);

	Optional<Establishment> findByIdForUpdate(UUID id);

	List<Establishment> findAll();

	Establishment disable(UUID id);

	Establishment enable(UUID id);
}