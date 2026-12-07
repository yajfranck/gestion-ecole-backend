package com.galactique.gestionecole.schoolclasses.infrastructure.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import jakarta.persistence.LockModeType;

public interface SchoolClassJpaRepository extends JpaRepository<SchoolClassEntity, UUID> {
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT c FROM SchoolClassEntity c WHERE c.id = :id AND c.establishmentId = :establishmentId "
		+ "AND c.enabled = true")
	Optional<SchoolClassEntity> findForUpdate(UUID id, UUID establishmentId);

	boolean existsByEstablishmentIdAndCodeIgnoreCase(UUID establishmentId, String code);

	boolean existsByEstablishmentIdAndCodeIgnoreCaseAndIdNot(UUID establishmentId, String code, UUID id);

	List<SchoolClassEntity> findAllByEstablishmentIdAndEnabledTrueOrderByNameAsc(UUID establishmentId);

	Optional<SchoolClassEntity> findByIdAndEstablishmentIdAndEnabledTrue(UUID id, UUID establishmentId);

	Optional<SchoolClassEntity> findByIdAndEstablishmentId(UUID id, UUID establishmentId);
}
