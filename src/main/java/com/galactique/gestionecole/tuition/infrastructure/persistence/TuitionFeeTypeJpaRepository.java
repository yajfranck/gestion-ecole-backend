package com.galactique.gestionecole.tuition.infrastructure.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import jakarta.persistence.LockModeType;

public interface TuitionFeeTypeJpaRepository extends JpaRepository<TuitionFeeTypeEntity, UUID> {
	@Query("select coalesce(max(t.paymentPriority),0) from TuitionFeeTypeEntity t where t.establishmentId = :establishmentId")
	int maxPaymentPriority(UUID establishmentId);
	List<TuitionFeeTypeEntity> findAllByEstablishmentIdAndEnabledTrueOrderByNameAsc(UUID establishmentId);
	Optional<TuitionFeeTypeEntity> findByIdAndEstablishmentId(UUID id, UUID establishmentId);
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select type from TuitionFeeTypeEntity type where type.id = :id and type.establishmentId = :establishmentId and type.enabled = true")
	Optional<TuitionFeeTypeEntity> findForUpdate(UUID id, UUID establishmentId);
	boolean existsByEstablishmentIdAndCodeIgnoreCase(UUID establishmentId, String code);
	boolean existsByEstablishmentIdAndNameIgnoreCase(UUID establishmentId, String name);
	boolean existsByEstablishmentIdAndNameIgnoreCaseAndIdNot(UUID establishmentId, String name, UUID id);
}
