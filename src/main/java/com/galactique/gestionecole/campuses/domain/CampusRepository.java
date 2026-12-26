package com.galactique.gestionecole.campuses.domain;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CampusRepository {
	void insert(Campus campus);

	void update(Campus campus);

	List<Campus> findAll(UUID establishmentId, boolean includeArchived);

	/** Verrouille le campus : son archivage et le rattachement d'une salle ne peuvent pas se croiser. */
	Optional<Campus> findForUpdate(UUID establishmentId, UUID campusId);

	boolean codeExists(UUID establishmentId, String code, UUID exceptId);

	/** Salle active rattachée au campus dans une année active non terminée. */
	boolean isUsedInOpenYear(UUID establishmentId, UUID campusId, LocalDate today);

	boolean academicYearExists(UUID establishmentId, UUID academicYearId);

	List<CampusSummary> summarize(UUID establishmentId, UUID academicYearId);
}
