package com.galactique.gestionecole.schoolclasses.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SchoolClassRepository {
	SchoolClass save(UUID establishmentId, String code, String name, String series);

	boolean existsByEstablishmentIdAndCode(UUID establishmentId, String code);

	boolean existsByEstablishmentIdAndCodeAndIdNot(UUID establishmentId, String code, UUID schoolClassId);

	List<SchoolClass> findAllByEstablishmentId(UUID establishmentId);

	Optional<SchoolClass> findByIdAndEstablishmentId(UUID schoolClassId, UUID establishmentId);

	Optional<SchoolClass> findIncludingArchivedByIdAndEstablishmentId(UUID schoolClassId, UUID establishmentId);

	SchoolClass update(UUID schoolClassId, UUID establishmentId, String code, String name, String series);

	SchoolClass archive(UUID schoolClassId, UUID establishmentId);

	Optional<SchoolClass> findForUpdate(UUID schoolClassId, UUID establishmentId);
}
