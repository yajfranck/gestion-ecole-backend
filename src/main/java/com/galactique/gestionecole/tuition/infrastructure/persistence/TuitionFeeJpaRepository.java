package com.galactique.gestionecole.tuition.infrastructure.persistence;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TuitionFeeJpaRepository extends JpaRepository<TuitionFeeEntity, UUID> {
	boolean existsByEstablishmentIdAndFeeTypeId(UUID establishmentId, UUID feeTypeId);
	@EntityGraph(attributePaths = "schoolClasses")
	List<TuitionFeeEntity> findAllByEstablishmentIdAndAcademicYearIdOrderByCreatedAtAsc(
		UUID establishmentId, UUID academicYearId);
	@Query("select fee.id as id, fee.feeTypeId as feeTypeId from TuitionFeeEntity fee where fee.id in :ids")
	List<FeeTypeLink> findFeeTypeLinks(@Param("ids") Collection<UUID> ids);
	interface FeeTypeLink {
		UUID getId();
		UUID getFeeTypeId();
	}
	@EntityGraph(attributePaths = "schoolClasses")
	Optional<TuitionFeeEntity> findByIdAndEstablishmentIdAndAcademicYearId(
		UUID id, UUID establishmentId, UUID academicYearId);
}
