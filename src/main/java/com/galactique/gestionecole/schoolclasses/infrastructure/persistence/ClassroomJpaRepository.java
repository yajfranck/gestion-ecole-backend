package com.galactique.gestionecole.schoolclasses.infrastructure.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;

public interface ClassroomJpaRepository extends JpaRepository<ClassroomEntity, UUID> {
	List<ClassroomEntity> findAllByEstablishmentIdAndAcademicYearIdAndSchoolClassIdAndEnabledTrueOrderByNameAscIdAsc(
		UUID establishmentId, UUID academicYearId, UUID schoolClassId);
	Optional<ClassroomEntity> findByIdAndEstablishmentIdAndAcademicYearIdAndSchoolClassIdAndEnabledTrue(
		UUID id, UUID establishmentId, UUID academicYearId, UUID schoolClassId);
	@Query(value = "SELECT COUNT(*) FROM enrollments WHERE classroom_id = :classroomId AND status = 'ACTIVE'", nativeQuery = true)
	long countEnrollments(UUID classroomId);
	@Query(value = "SELECT s.id AS schoolClassId, COUNT(c.id) AS classroomCount, "
		+ "COALESCE(SUM(c.max_students), 0) AS totalCapacity, "
		+ "(SELECT COUNT(e.id) FROM enrollments e WHERE e.establishment_id = s.establishment_id "
		+ "AND e.academic_year_id = :academicYearId AND e.school_class_id = s.id AND e.status = 'ACTIVE') "
		+ "AS enrolledStudentCount, "
		+ "(SELECT COUNT(e.id) FROM enrollments e WHERE e.establishment_id = s.establishment_id "
		+ "AND e.academic_year_id = :academicYearId AND e.school_class_id = s.id AND e.status = 'ACTIVE' "
		+ "AND e.classroom_id IS NULL) AS unassignedStudentCount FROM school_classes s LEFT JOIN classrooms c ON c.school_class_id = s.id "
		+ "AND c.establishment_id = s.establishment_id AND c.academic_year_id = :academicYearId AND c.enabled = TRUE "
		+ "WHERE s.establishment_id = :establishmentId GROUP BY s.id, s.establishment_id", nativeQuery = true)
	List<ClassroomStatisticsProjection> findStatisticsByEstablishmentIdAndAcademicYearId(
		@Param("establishmentId") UUID establishmentId, @Param("academicYearId") UUID academicYearId);
	/** Inscriptions actives par salle active de la classe et de l'année ; une salle vide est absente. */
	@Query(value = "SELECT e.classroom_id AS classroomId, COUNT(e.id) AS occupiedSeats FROM enrollments e "
		+ "JOIN classrooms c ON c.id = e.classroom_id AND c.establishment_id = e.establishment_id "
		+ "AND c.academic_year_id = e.academic_year_id AND c.school_class_id = :schoolClassId AND c.enabled = TRUE "
		+ "WHERE e.establishment_id = :establishmentId AND e.academic_year_id = :academicYearId "
		+ "AND e.status = 'ACTIVE' GROUP BY e.classroom_id", nativeQuery = true)
	List<ClassroomOccupancyProjection> countOccupiedSeats(@Param("establishmentId") UUID establishmentId,
		@Param("academicYearId") UUID academicYearId, @Param("schoolClassId") UUID schoolClassId);
	@Query(value = "SELECT COUNT(*) FROM timetable_entries WHERE classroom_id = :classroomId AND enabled = TRUE", nativeQuery = true)
	long countTimetableEntries(UUID classroomId);
	Optional<ClassroomEntity> findByIdAndEstablishmentIdAndAcademicYearIdAndEnabledTrue(
		UUID id, UUID establishmentId, UUID academicYearId);
}
