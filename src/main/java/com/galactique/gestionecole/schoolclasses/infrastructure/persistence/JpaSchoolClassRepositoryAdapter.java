package com.galactique.gestionecole.schoolclasses.infrastructure.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.schoolclasses.domain.SchoolClass;
import com.galactique.gestionecole.schoolclasses.domain.SchoolClassRepository;

@Repository
public class JpaSchoolClassRepositoryAdapter implements SchoolClassRepository {
	private final SchoolClassJpaRepository jpaRepository;

	public JpaSchoolClassRepositoryAdapter(SchoolClassJpaRepository jpaRepository) {
		this.jpaRepository = jpaRepository;
	}

	@Override
	@Transactional
	public SchoolClass save(UUID establishmentId, String code, String name, String series) {
		return jpaRepository.saveAndFlush(new SchoolClassEntity(establishmentId, code, name,
			SchoolClass.normalizeSeries(series)))
			.toDomain();
	}

	@Override
	@Transactional(readOnly = true)
	public boolean existsByEstablishmentIdAndCode(UUID establishmentId, String code) {
		return jpaRepository.existsByEstablishmentIdAndCodeIgnoreCase(establishmentId, code);
	}

	@Override
	@Transactional(readOnly = true)
	public boolean existsByEstablishmentIdAndCodeAndIdNot(UUID establishmentId, String code, UUID schoolClassId) {
		return jpaRepository.existsByEstablishmentIdAndCodeIgnoreCaseAndIdNot(establishmentId, code, schoolClassId);
	}

	@Override
	@Transactional(readOnly = true)
	public List<SchoolClass> findAllByEstablishmentId(UUID establishmentId) {
		return jpaRepository.findAllByEstablishmentIdAndEnabledTrueOrderByNameAsc(establishmentId)
			.stream().map(SchoolClassEntity::toDomain).toList();
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<SchoolClass> findByIdAndEstablishmentId(UUID schoolClassId, UUID establishmentId) {
		return jpaRepository.findByIdAndEstablishmentIdAndEnabledTrue(schoolClassId, establishmentId)
			.map(SchoolClassEntity::toDomain);
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<SchoolClass> findIncludingArchivedByIdAndEstablishmentId(UUID schoolClassId, UUID establishmentId) {
		return jpaRepository.findByIdAndEstablishmentId(schoolClassId, establishmentId)
			.map(SchoolClassEntity::toDomain);
	}

	@Override
	@Transactional
	public SchoolClass update(UUID schoolClassId, UUID establishmentId, String code, String name, String series) {
		SchoolClassEntity entity = jpaRepository.findByIdAndEstablishmentIdAndEnabledTrue(
			schoolClassId, establishmentId).orElseThrow();
		entity.update(code, name, SchoolClass.normalizeSeries(series));
		return entity.toDomain();
	}

	@Override
	@Transactional
	public SchoolClass archive(UUID schoolClassId, UUID establishmentId) {
		SchoolClassEntity entity = jpaRepository.findByIdAndEstablishmentIdAndEnabledTrue(
			schoolClassId, establishmentId).orElseThrow();
		entity.archive();
		return entity.toDomain();
	}

	@Override
	@Transactional
	public Optional<SchoolClass> findForUpdate(UUID schoolClassId, UUID establishmentId) {
		return jpaRepository.findForUpdate(schoolClassId, establishmentId).map(SchoolClassEntity::toDomain);
	}
}
