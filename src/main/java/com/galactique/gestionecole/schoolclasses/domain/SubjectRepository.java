package com.galactique.gestionecole.schoolclasses.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SubjectRepository {
	Subject save(UUID establishmentId, String code, String name);
	default Subject save(UUID establishmentId, String name) { return save(establishmentId, null, name); }

	boolean existsByEstablishmentIdAndCode(UUID establishmentId, String code);

	boolean existsByEstablishmentIdAndCodeAndIdNot(UUID establishmentId, String code, UUID subjectId);

	boolean hasActiveClassAssignments(UUID establishmentId, UUID subjectId);

	List<Subject> findAllByEstablishmentId(UUID establishmentId);

	/** Matières actives triées par nom, code puis identifiant. */
	SubjectPage findPageByEstablishmentId(UUID establishmentId, int page, int size);

	/** Recherche dans le nom et le code, sans tenir compte de la casse. */
	SubjectPage searchByEstablishmentId(UUID establishmentId, String search, int page, int size);

	Optional<Subject> findByIdAndEstablishmentId(UUID subjectId, UUID establishmentId);

	Subject update(UUID subjectId, UUID establishmentId, String code, String name);

	Subject archive(UUID subjectId, UUID establishmentId);
}
