package com.galactique.gestionecole.students.infrastructure.persistence;

import com.galactique.gestionecole.shared.ResultPage;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.galactique.gestionecole.students.domain.StudentStatus;

import jakarta.persistence.LockModeType;

public interface StudentJpaRepository extends JpaRepository<StudentEntity, UUID> {
	@Query(value = "SELECT COUNT(*) FROM enrollments e JOIN academic_years y ON y.id = e.academic_year_id "
		+ "WHERE e.student_id = :studentId AND e.establishment_id = :establishmentId AND e.status = 'ACTIVE' "
		+ "AND y.enabled = TRUE AND y.ends_on >= :today", nativeQuery = true)
	long countOpenYearEnrollments(@Param("studentId") UUID studentId, @Param("establishmentId") UUID establishmentId,
		@Param("today") java.time.LocalDate today);

	@Query("select s.id from StudentEntity s where s.establishmentId = :school and s.nationalStudentNumber = :number")
	Optional<UUID> findIdByNationalStudentNumber(@Param("school") UUID school, @Param("number") String number);

	boolean existsByEstablishmentIdAndStudentNumber(UUID establishmentId, String studentNumber);

	@Query(value = "select nextval('student_number_sequence')", nativeQuery = true)
	long nextStudentNumber();

	List<StudentEntity> findAllByEstablishmentIdAndEnabledTrueOrderByLastNameAscFirstNameAscStudentNumberAsc(
		UUID establishmentId);

	Page<StudentEntity> findAllByEstablishmentIdAndEnabledTrue(UUID establishmentId, Pageable pageable);

	@Query("""
		select s from StudentEntity s where s.establishmentId = :school and s.enabled = true
		and (""" + ResultPage.JPQL_FOLD + "concat(s.firstName, ' ', s.lastName)" + ResultPage.JPQL_UNFOLD + """
			 like :pattern escape '!'
			or """ + ResultPage.JPQL_FOLD + "concat(s.lastName, ' ', s.firstName)" + ResultPage.JPQL_UNFOLD + """
			 like :pattern escape '!'
			or lower(s.studentNumber) like :pattern escape '!'
			or lower(s.nationalStudentNumber) like :pattern escape '!')
		""")
	Page<StudentEntity> search(@Param("school") UUID school, @Param("pattern") String pattern, Pageable pageable);

	@Query("""
		select s from StudentEntity s where s.establishmentId = :school and s.status = :status
		and (""" + ResultPage.JPQL_FOLD + "concat(s.firstName, ' ', s.lastName)" + ResultPage.JPQL_UNFOLD + """
			 like :pattern escape '!'
			or """ + ResultPage.JPQL_FOLD + "concat(s.lastName, ' ', s.firstName)" + ResultPage.JPQL_UNFOLD + """
			 like :pattern escape '!'
			or lower(s.studentNumber) like :pattern escape '!'
			or lower(s.nationalStudentNumber) like :pattern escape '!')
		""")
	Page<StudentEntity> searchByStatus(@Param("school") UUID school, @Param("status") StudentStatus status,
		@Param("pattern") String pattern, Pageable pageable);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select s from StudentEntity s where s.id = :id and s.establishmentId = :school")
	Optional<StudentEntity> findForUpdate(@Param("id") UUID id, @Param("school") UUID school);

	@Query(value = "SELECT COUNT(*) FROM enrollments e WHERE e.student_id = :studentId "
		+ "AND e.establishment_id = :establishmentId AND e.status = 'ACTIVE'", nativeQuery = true)
	long countActiveEnrollments(@Param("studentId") UUID studentId, @Param("establishmentId") UUID establishmentId);

	List<StudentEntity> findAllByEstablishmentIdAndIdInAndEnabledTrue(UUID establishmentId, List<UUID> ids);

	Optional<StudentEntity> findByIdAndEstablishmentIdAndEnabledTrue(UUID id, UUID establishmentId);

	Optional<StudentEntity> findByIdAndEstablishmentId(UUID id, UUID establishmentId);
}