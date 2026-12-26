package com.galactique.gestionecole.schoolclasses.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SchoolClassRepository {
	SchoolClass save(UUID establishmentId, String code, String name, String series);

	boolean existsByEstablishmentIdAndCode(UUID establishmentId, String code);

	boolean existsByEstablishmentIdAndCodeAndIdNot(UUID establishmentId, String code, UUID schoolClassId);

	List<SchoolClass> findAllByEstablishmentId(UUID establishmentId);

	/** Classes actives dont le nom, le code ou la série contient la recherche ; null pour ne pas filtrer. */
	com.galactique.gestionecole.shared.ResultPage<SchoolClass> search(UUID establishmentId, String search, String series, int page, int size);

	/** Séries distinctes des classes actives, par ordre alphabétique. */
	List<String> findSeries(UUID establishmentId);

	Optional<SchoolClass> findByIdAndEstablishmentId(UUID schoolClassId, UUID establishmentId);

	Optional<SchoolClass> findIncludingArchivedByIdAndEstablishmentId(UUID schoolClassId, UUID establishmentId);

	SchoolClass update(UUID schoolClassId, UUID establishmentId, String code, String name, String series);

	SchoolClass archive(UUID schoolClassId, UUID establishmentId);

	/** Inscriptions actives, salles ou créneaux d'une année active qui n'est pas terminée à la date donnée. */
	boolean isUsedInOpenYear(UUID schoolClassId, UUID establishmentId, java.time.LocalDate today);

	/** Créneaux actifs de la matière pour cette classe, dans une année active non terminée. */
	boolean isSubjectScheduledInOpenYear(UUID schoolClassId, UUID subjectId, UUID establishmentId,
		java.time.LocalDate today);

	Optional<SchoolClass> findForUpdate(UUID schoolClassId, UUID establishmentId);
}
