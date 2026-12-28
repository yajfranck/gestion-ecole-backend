package com.galactique.gestionecole.enrollments.infrastructure.persistence;

import java.util.List;
import java.util.UUID;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface EnrollmentJpaRepository extends JpaRepository<EnrollmentEntity, UUID> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select e from EnrollmentEntity e where e.id=:id and e.establishmentId=:school and e.academicYearId=:year and e.status='ACTIVE'")
    Optional<EnrollmentEntity> findActiveForUpdate(@org.springframework.data.repository.query.Param("school") UUID school,
        @org.springframework.data.repository.query.Param("year") UUID year,@org.springframework.data.repository.query.Param("id") UUID id);
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select e from EnrollmentEntity e where e.establishmentId=:school and e.academicYearId=:year and e.studentId in :students and e.status='ACTIVE' order by e.id")
    List<EnrollmentEntity> findActiveForUpdateByStudentIds(@org.springframework.data.repository.query.Param("school") UUID school,
        @org.springframework.data.repository.query.Param("year") UUID year,
        @org.springframework.data.repository.query.Param("students") java.util.Collection<UUID> students);
	Optional<EnrollmentEntity> findByIdAndEstablishmentIdAndAcademicYearId(UUID id, UUID establishmentId, UUID academicYearId);
	boolean existsByStudentIdAndAcademicYearIdAndStatus(UUID studentId, UUID academicYearId, String status);
	long countByClassroomIdAndStatus(UUID classroomId, String status);

	List<EnrollmentEntity> findAllByEstablishmentIdAndAcademicYearIdOrderByCreatedAtAsc(
		UUID establishmentId, UUID academicYearId);

	List<EnrollmentEntity> findAllByEstablishmentIdAndAcademicYearIdAndSchoolClassIdOrderByCreatedAtAsc(
		UUID establishmentId, UUID academicYearId, UUID schoolClassId);

	List<EnrollmentEntity> findAllByEstablishmentIdAndAcademicYearIdAndSchoolClassIdAndStatusOrderByCreatedAtAsc(
		UUID establishmentId, UUID academicYearId, UUID schoolClassId, String status);

	List<EnrollmentEntity> findAllByEstablishmentIdAndAcademicYearIdAndSchoolClassIdAndClassroomIdAndStatusOrderByCreatedAtAsc(
		UUID establishmentId, UUID academicYearId, UUID schoolClassId, UUID classroomId, String status);

	List<EnrollmentEntity> findAllByEstablishmentIdAndAcademicYearIdAndStudentIdOrderByCreatedAtDesc(
		UUID establishmentId, UUID academicYearId, UUID studentId);

	Optional<EnrollmentEntity> findByIdAndEstablishmentId(UUID id, UUID establishmentId);
}
