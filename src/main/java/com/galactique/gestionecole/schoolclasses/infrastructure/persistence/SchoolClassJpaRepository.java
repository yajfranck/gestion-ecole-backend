package com.galactique.gestionecole.schoolclasses.infrastructure.persistence;

import com.galactique.gestionecole.shared.ResultPage;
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

	@Query(value = "SELECT COUNT(*) FROM academic_years y WHERE y.establishment_id = :establishmentId "
		+ "AND y.enabled = TRUE AND y.ends_on >= :today AND ("
		+ "EXISTS (SELECT 1 FROM enrollments e WHERE e.academic_year_id = y.id AND e.school_class_id = :id AND e.status = 'ACTIVE') "
		+ "OR EXISTS (SELECT 1 FROM classrooms r WHERE r.academic_year_id = y.id AND r.school_class_id = :id AND r.enabled = TRUE) "
		+ "OR EXISTS (SELECT 1 FROM timetable_entries t WHERE t.academic_year_id = y.id AND t.school_class_id = :id AND t.enabled = TRUE))",
		nativeQuery = true)
	long countOpenYearUsages(UUID id, UUID establishmentId, java.time.LocalDate today);

	@Query(value = "SELECT COUNT(*) FROM timetable_entries t JOIN academic_years y ON y.id = t.academic_year_id "
		+ "WHERE t.establishment_id = :establishmentId AND t.school_class_id = :id AND t.subject_id = :subjectId "
		+ "AND t.enabled = TRUE AND y.enabled = TRUE AND y.ends_on >= :today", nativeQuery = true)
	long countOpenYearSubjectEntries(UUID id, UUID subjectId, UUID establishmentId, java.time.LocalDate today);

	boolean existsByEstablishmentIdAndCodeIgnoreCase(UUID establishmentId, String code);

	boolean existsByEstablishmentIdAndCodeIgnoreCaseAndIdNot(UUID establishmentId, String code, UUID id);

	List<SchoolClassEntity> findAllByEstablishmentIdAndEnabledTrueOrderByNameAsc(UUID establishmentId);

	@Query("""
		select c from SchoolClassEntity c where c.establishmentId = :establishmentId and c.enabled = true
		and (:series = '' or c.series = :series)
		and (""" + ResultPage.JPQL_FOLD + "c.name" + ResultPage.JPQL_UNFOLD + """
			 like :pattern escape '!' or lower(c.code) like :pattern escape '!'
			or """ + ResultPage.JPQL_FOLD + "coalesce(c.series, '')" + ResultPage.JPQL_UNFOLD + """
			 like :pattern escape '!')
		order by c.name, c.code, c.id
		""")
	org.springframework.data.domain.Page<SchoolClassEntity> search(UUID establishmentId, String pattern, String series,
		org.springframework.data.domain.Pageable pageable);

	@Query("select distinct c.series from SchoolClassEntity c where c.establishmentId = :establishmentId and c.enabled = true "
		+ "and c.series is not null and c.series <> '' order by c.series")
	List<String> findSeries(UUID establishmentId);

	Optional<SchoolClassEntity> findByIdAndEstablishmentIdAndEnabledTrue(UUID id, UUID establishmentId);

	Optional<SchoolClassEntity> findByIdAndEstablishmentId(UUID id, UUID establishmentId);
}
