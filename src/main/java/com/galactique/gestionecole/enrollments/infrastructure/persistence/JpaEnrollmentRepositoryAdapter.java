package com.galactique.gestionecole.enrollments.infrastructure.persistence;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.enrollments.domain.Enrollment;
import com.galactique.gestionecole.enrollments.domain.EnrollmentRepository;

@Repository
public class JpaEnrollmentRepositoryAdapter implements EnrollmentRepository {
    @Override
    @Transactional
    public java.util.Optional<Enrollment> findActiveForUpdate(UUID school,UUID year,UUID id) {
        return jpaRepository.findActiveForUpdate(school,year,id).map(EnrollmentEntity::toDomain);
    }
	private final EnrollmentJpaRepository jpaRepository;

	public JpaEnrollmentRepositoryAdapter(EnrollmentJpaRepository jpaRepository) {
		this.jpaRepository = jpaRepository;
	}

	@Override
	@Transactional
	public Enrollment save(UUID establishmentId, UUID studentId, UUID academicYearId, UUID schoolClassId, UUID classroomId,
		boolean advanceAccepted, String paymentDecisionBy) {
		return jpaRepository.saveAndFlush(
			new EnrollmentEntity(establishmentId, studentId, academicYearId, schoolClassId, classroomId,
				advanceAccepted, paymentDecisionBy))
			.toDomain();
	}

	@Override
	@Transactional(readOnly = true)
	public java.util.Optional<Enrollment> findById(UUID establishmentId, UUID academicYearId, UUID enrollmentId) {
		return jpaRepository.findByIdAndEstablishmentIdAndAcademicYearId(enrollmentId, establishmentId, academicYearId)
			.map(EnrollmentEntity::toDomain);
	}

	@Override
	@Transactional
	public Enrollment updateClassroom(Enrollment enrollment, UUID classroomId) {
		var entity = jpaRepository.findByIdAndEstablishmentIdAndAcademicYearId(enrollment.id(),
			enrollment.establishmentId(), enrollment.academicYearId()).orElseThrow();
		entity.changeClassroom(classroomId);
		return jpaRepository.saveAndFlush(entity).toDomain();
	}

	@Override
	@Transactional
	public Enrollment updateRepeating(Enrollment enrollment, Boolean repeating) {
		var entity = jpaRepository.findByIdAndEstablishmentIdAndAcademicYearId(enrollment.id(),
			enrollment.establishmentId(), enrollment.academicYearId()).orElseThrow();
		entity.changeRepeating(repeating);
		return jpaRepository.saveAndFlush(entity).toDomain();
	}

	@Override
	@Transactional
	public List<Enrollment> findActiveForUpdateByStudentIds(UUID establishmentId, UUID academicYearId,
		List<UUID> studentIds) {
		if (studentIds.isEmpty()) {
			return List.of();
		}
		return jpaRepository.findActiveForUpdateByStudentIds(establishmentId, academicYearId, studentIds).stream()
			.map(EnrollmentEntity::toDomain).toList();
	}

    @Override
    @Transactional
    public Enrollment cancel(Enrollment enrollment,java.time.Instant at,String actor,String reason) {
        var entity=jpaRepository.findByIdAndEstablishmentIdAndAcademicYearId(enrollment.id(),enrollment.establishmentId(),enrollment.academicYearId()).orElseThrow();
        entity.cancel(at,actor,reason);
        return jpaRepository.saveAndFlush(entity).toDomain();
    }
	@Override
	@Transactional(readOnly = true)
	public boolean existsActiveByStudentIdAndAcademicYearId(UUID studentId, UUID academicYearId) {
		return jpaRepository.existsByStudentIdAndAcademicYearIdAndStatus(studentId, academicYearId, "ACTIVE");
	}

	@Override
	@Transactional(readOnly = true)
	public long countByClassroomId(UUID classroomId) {
		return jpaRepository.countByClassroomIdAndStatus(classroomId, "ACTIVE");
	}

	@Override
	@Transactional(readOnly = true)
	public List<Enrollment> findAllByEstablishmentIdAndAcademicYearId(UUID establishmentId, UUID academicYearId) {
		return jpaRepository.findAllByEstablishmentIdAndAcademicYearIdOrderByCreatedAtAsc(
			establishmentId, academicYearId).stream().map(EnrollmentEntity::toDomain).toList();
	}

	@Override
	@Transactional(readOnly = true)
	public List<Enrollment> findAllByEstablishmentIdAndAcademicYearIdAndSchoolClassId(
		UUID establishmentId, UUID academicYearId, UUID schoolClassId) {
		return jpaRepository.findAllByEstablishmentIdAndAcademicYearIdAndSchoolClassIdOrderByCreatedAtAsc(
			establishmentId, academicYearId, schoolClassId).stream().map(EnrollmentEntity::toDomain).toList();
	}

	@Override
	@Transactional(readOnly = true)
	public List<Enrollment> findActiveByClass(UUID establishmentId, UUID academicYearId, UUID schoolClassId, UUID classroomId) {
		var entities = classroomId == null
			? jpaRepository.findAllByEstablishmentIdAndAcademicYearIdAndSchoolClassIdAndStatusOrderByCreatedAtAsc(
				establishmentId, academicYearId, schoolClassId, "ACTIVE")
			: jpaRepository.findAllByEstablishmentIdAndAcademicYearIdAndSchoolClassIdAndClassroomIdAndStatusOrderByCreatedAtAsc(
				establishmentId, academicYearId, schoolClassId, classroomId, "ACTIVE");
		return entities.stream().map(EnrollmentEntity::toDomain).toList();
	}

	@Override
	@Transactional(readOnly = true)
	public java.util.Optional<Enrollment> findByEstablishmentIdAndAcademicYearIdAndStudentId(
		UUID establishmentId, UUID academicYearId, UUID studentId) {
		var all = findAllByStudent(establishmentId, academicYearId, studentId);
		return all.stream().filter(Enrollment::active).findFirst().or(() -> all.stream().findFirst());
	}

	@Override
	@Transactional(readOnly = true)
	public List<Enrollment> findAllByStudent(UUID establishmentId, UUID academicYearId, UUID studentId) {
		return jpaRepository.findAllByEstablishmentIdAndAcademicYearIdAndStudentIdOrderByCreatedAtDesc(
			establishmentId, academicYearId, studentId).stream().map(EnrollmentEntity::toDomain).toList();
	}
}
