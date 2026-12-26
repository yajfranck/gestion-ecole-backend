package com.galactique.gestionecole.establishments.infrastructure.persistence;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.establishments.domain.Establishment;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.establishments.domain.EstablishmentType;

@Repository
public class JpaEstablishmentRepositoryAdapter implements EstablishmentRepository {
	private final EstablishmentJpaRepository jpaRepository;

	public JpaEstablishmentRepositoryAdapter(EstablishmentJpaRepository jpaRepository) {
		this.jpaRepository = jpaRepository;
	}

	@Override
	@Transactional
	public Establishment save(String code, String name, String city, Set<EstablishmentType> types) {
		return toDomain(jpaRepository.saveAndFlush(new EstablishmentEntity(
			code.strip().toUpperCase(Locale.ROOT), name.strip(), city, types)));
	}

	@Override
	@Transactional
	public Establishment update(UUID establishmentId, String code, String name, String city, Set<EstablishmentType> types) {
		EstablishmentEntity entity = jpaRepository.findById(establishmentId).orElseThrow();
		entity.update(code, name, city, types);
		jpaRepository.flush();
		return toDomain(entity);
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<Establishment> findById(UUID id) {
		return jpaRepository.findById(id).map(this::toDomain);
	}

	@Override
	@Transactional
	public Optional<Establishment> findByIdForUpdate(UUID id) {
		return jpaRepository.findByIdForUpdate(id).map(this::toDomain);
	}

	@Override
	@Transactional(readOnly = true)
	public List<Establishment> findAll() {
		return jpaRepository.findAll().stream().map(this::toDomain).toList();
	}

	@Override
	@Transactional
	public Establishment disable(UUID id) {
		EstablishmentEntity entity = jpaRepository.findById(id).orElseThrow();
		entity.disable();
		return toDomain(entity);
	}

	@Override
	@Transactional
	public Establishment enable(UUID id) {
		EstablishmentEntity entity = jpaRepository.findById(id).orElseThrow();
		entity.enable();
		return toDomain(entity);
	}

	private Establishment toDomain(EstablishmentEntity entity) {
		return new Establishment(entity.getId(), entity.getCode(), entity.getName(), entity.getCity(), entity.getTypes(),
			entity.isEnabled(), entity.getCreatedAt(), entity.getUpdatedAt());
	}
}