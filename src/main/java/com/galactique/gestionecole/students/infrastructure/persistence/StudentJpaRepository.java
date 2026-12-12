package com.galactique.gestionecole.students.infrastructure.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StudentJpaRepository extends JpaRepository<StudentEntity, UUID> {
	boolean existsByEstablishmentIdAndStudentNumber(UUID establishmentId, String studentNumber);

	@Query(value = "select nextval('student_number_sequence')", nativeQuery = true)
	long nextStudentNumber();

	List<StudentEntity> findAllByEstablishmentIdAndEnabledTrueOrderByLastNameAscFirstNameAscStudentNumberAsc(
		UUID establishmentId);

	Page<StudentEntity> findAllByEstablishmentIdAndEnabledTrue(UUID establishmentId, Pageable pageable);

	@Query("""
		select s from StudentEntity s where s.establishmentId = :school and s.enabled = true
		and (lower(concat(s.firstName, ' ', s.lastName)) like :pattern escape '!'
			or lower(concat(s.lastName, ' ', s.firstName)) like :pattern escape '!'
			or lower(s.studentNumber) like :pattern escape '!')
		""")
	Page<StudentEntity> search(@Param("school") UUID school, @Param("pattern") String pattern, Pageable pageable);

	List<StudentEntity> findAllByEstablishmentIdAndIdInAndEnabledTrue(UUID establishmentId, List<UUID> ids);

	Optional<StudentEntity> findByIdAndEstablishmentIdAndEnabledTrue(UUID id, UUID establishmentId);

	Optional<StudentEntity> findByIdAndEstablishmentId(UUID id, UUID establishmentId);
}