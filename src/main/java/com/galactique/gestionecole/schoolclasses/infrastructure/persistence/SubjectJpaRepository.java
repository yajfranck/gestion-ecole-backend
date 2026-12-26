package com.galactique.gestionecole.schoolclasses.infrastructure.persistence;

import com.galactique.gestionecole.shared.ResultPage;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SubjectJpaRepository extends JpaRepository<SubjectEntity, UUID> {
	boolean existsByEstablishmentIdAndCodeIgnoreCase(UUID establishmentId, String code);

	boolean existsByEstablishmentIdAndCodeIgnoreCaseAndIdNot(UUID establishmentId, String code, UUID id);

	List<SubjectEntity> findAllByEstablishmentIdAndEnabledTrueOrderByNameAsc(UUID establishmentId);

	Optional<SubjectEntity> findByIdAndEstablishmentIdAndEnabledTrue(UUID id, UUID establishmentId);

	// Tri sur le nom sans espaces de bord : les noms historiques sont stockés tels que saisis.
	@Query(value = """
		select s from SubjectEntity s where s.establishmentId = :school and s.enabled = true
		order by trim(s.name), s.code, s.id
		""", countQuery = """
		select count(s) from SubjectEntity s where s.establishmentId = :school and s.enabled = true
		""")
	Page<SubjectEntity> findActivePage(@Param("school") UUID school, Pageable pageable);

	@Query(value = """
		select s from SubjectEntity s where s.establishmentId = :school and s.enabled = true
		and (""" + ResultPage.JPQL_FOLD + "s.name" + ResultPage.JPQL_UNFOLD + """
			 like :pattern escape '!' or lower(s.code) like :pattern escape '!')
		order by trim(s.name), s.code, s.id
		""", countQuery = """
		select count(s) from SubjectEntity s where s.establishmentId = :school and s.enabled = true
		and (""" + ResultPage.JPQL_FOLD + "s.name" + ResultPage.JPQL_UNFOLD + """
			 like :pattern escape '!' or lower(s.code) like :pattern escape '!')
		""")
	Page<SubjectEntity> search(@Param("school") UUID school, @Param("pattern") String pattern, Pageable pageable);
}