package com.galactique.gestionecole.enrollments.domain;

import java.util.List;
import java.util.UUID;

public interface EnrollmentRepository {
	Enrollment save(UUID establishmentId, UUID studentId, UUID academicYearId, UUID schoolClassId, UUID classroomId,
		boolean advanceAccepted, String paymentDecisionBy);

	java.util.Optional<Enrollment> findById(UUID establishmentId, UUID academicYearId, UUID enrollmentId);

	java.util.Optional<Enrollment> findActiveForUpdate(UUID establishmentId, UUID academicYearId, UUID enrollmentId);
	Enrollment updateClassroom(Enrollment enrollment, UUID classroomId);

	Enrollment updateRepeating(Enrollment enrollment, Boolean repeating);

	/** Verrouille, dans l'ordre des identifiants, les inscriptions actives de l'année pour ces élèves. */
	List<Enrollment> findActiveForUpdateByStudentIds(UUID establishmentId, UUID academicYearId, List<UUID> studentIds);
	Enrollment cancel(Enrollment enrollment, java.time.Instant at, String actor, String reason);

	boolean existsActiveByStudentIdAndAcademicYearId(UUID studentId, UUID academicYearId);
	long countByClassroomId(UUID classroomId);

	List<Enrollment> findAllByEstablishmentIdAndAcademicYearId(UUID establishmentId, UUID academicYearId);

	List<Enrollment> findAllByEstablishmentIdAndAcademicYearIdAndSchoolClassId(
		UUID establishmentId, UUID academicYearId, UUID schoolClassId);

	/** Inscriptions actives d’une classe, dans l’ordre de création ; {@code classroomId} nul ne filtre pas la salle. */
	List<Enrollment> findActiveByClass(UUID establishmentId, UUID academicYearId, UUID schoolClassId, UUID classroomId);

	/** L’inscription active de l’élève pour l’année, à défaut la dernière annulée. */
	java.util.Optional<Enrollment> findByEstablishmentIdAndAcademicYearIdAndStudentId(
		UUID establishmentId, UUID academicYearId, UUID studentId);

	/** Toutes les inscriptions de l’élève pour l’année, annulées comprises, la plus récente en premier. */
	List<Enrollment> findAllByStudent(UUID establishmentId, UUID academicYearId, UUID studentId);

}
