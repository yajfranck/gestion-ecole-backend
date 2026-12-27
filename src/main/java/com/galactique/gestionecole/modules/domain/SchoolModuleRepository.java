package com.galactique.gestionecole.modules.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.galactique.gestionecole.shared.ResultPage;

public interface SchoolModuleRepository {
	record School(UUID id, String code, String name) { }

	Set<SchoolModule> findDisabled(UUID establishmentId);

	/** Modules coupés des écoles demandées ; une école sans module coupé est absente du résultat. */
	Map<UUID, Set<SchoolModule>> findDisabled(Collection<UUID> establishmentIds);

	Map<UUID, Set<SchoolModule>> findAllDisabled();

	/** Écoles ouvertes, par nom. */
	ResultPage<School> findSchools(String search, int page, int size);

	/** L'école doit être verrouillée par l'appelant. */
	void save(UUID establishmentId, SchoolModule module, boolean enabled, String actor, Instant at);
}
