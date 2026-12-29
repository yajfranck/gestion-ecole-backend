package com.galactique.gestionecole.students.infrastructure.persistence;

import com.galactique.gestionecole.shared.ResultPage;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.students.domain.Student;
import com.galactique.gestionecole.students.domain.StudentCivilStatus;
import com.galactique.gestionecole.students.domain.StudentPage;
import com.galactique.gestionecole.students.domain.StudentRepository;
import com.galactique.gestionecole.students.domain.StudentStatus;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@Repository
public class JpaStudentRepositoryAdapter implements StudentRepository {
	private final StudentJpaRepository jpaRepository;
	@PersistenceContext private EntityManager entityManager;

	public JpaStudentRepositoryAdapter(StudentJpaRepository jpaRepository) {
		this.jpaRepository = jpaRepository;
	}

	@Override
	@Transactional
	public Student save(UUID establishmentId, String firstName, String lastName) {
		String studentNumber = nextStudentNumber(establishmentId);
		return toDomain(jpaRepository.saveAndFlush(
			new StudentEntity(establishmentId, studentNumber, firstName, lastName)));
	}

	@Override
	@Transactional
	public Student save(UUID establishmentId, String firstName, String lastName, java.time.LocalDate dateOfBirth) {
		StudentEntity entity = new StudentEntity(establishmentId, nextStudentNumber(establishmentId), firstName, lastName);
		entity.setDateOfBirth(dateOfBirth);
		return toDomain(jpaRepository.saveAndFlush(entity));
	}

	@Override
	@Transactional
	public Student updateProfile(UUID studentId, UUID establishmentId, String firstName, String lastName,
		java.time.LocalDate dateOfBirth) {
		StudentEntity entity = jpaRepository.findByIdAndEstablishmentIdAndEnabledTrue(studentId, establishmentId).orElseThrow();
		entity.updateProfile(firstName, lastName);
		entity.setDateOfBirth(dateOfBirth);
		return toDomain(entity);
	}

	@Override
	@Transactional(readOnly = true)
	public List<Student> findAllByEstablishmentId(UUID establishmentId) {
		return jpaRepository.findAllByEstablishmentIdAndEnabledTrueOrderByLastNameAscFirstNameAscStudentNumberAsc(
			establishmentId).stream().map(this::toDomain).toList();
	}

	@Override
	@Transactional(readOnly = true)
	public StudentPage findPageByEstablishmentId(UUID establishmentId, int page, int size) {
		// Même ordre que la liste non paginée ; le numéro d’élève départage les homonymes de façon stable.
		var pageable = PageRequest.of(page, size, Sort.by("lastName", "firstName", "studentNumber"));
		var result = jpaRepository.findAllByEstablishmentIdAndEnabledTrue(establishmentId, pageable);
		return new StudentPage(result.getContent().stream().map(this::toDomain).toList(), page, size,
			result.getTotalElements());
	}

	@Override
	@Transactional(readOnly = true)
	public StudentPage searchByEstablishmentId(UUID establishmentId, String search, int page, int size) {
		// Les jokers saisis sont recherchés littéralement.
		var result = jpaRepository.search(establishmentId, pattern(search),
			PageRequest.of(page, size, Sort.by("lastName", "firstName", "studentNumber")));
		return new StudentPage(result.getContent().stream().map(this::toDomain).toList(), page, size,
			result.getTotalElements());
	}

	private static String pattern(String search) {
		return ResultPage.pattern(search);
	}

	@Override
	@Transactional(readOnly = true)
	public StudentPage findPageByStatus(UUID establishmentId, StudentStatus status, String search, int page, int size) {
		var result = jpaRepository.searchByStatus(establishmentId, status, pattern(search == null ? "" : search),
			PageRequest.of(page, size, Sort.by("lastName", "firstName", "studentNumber")));
		return new StudentPage(result.getContent().stream().map(this::toDomain).toList(), page, size,
			result.getTotalElements());
	}

	@Override
	@Transactional
	public Optional<Student> findForUpdate(UUID studentId, UUID establishmentId) {
		return jpaRepository.findForUpdate(studentId, establishmentId).map(entity -> {
			// Une fiche déjà suivie garderait sinon le statut lu avant l'obtention du verrou.
			entityManager.refresh(entity);
			return toDomain(entity);
		});
	}

	@Override
	@Transactional
	public Student updateStatus(UUID studentId, UUID establishmentId, StudentStatus status) {
		StudentEntity entity = jpaRepository.findByIdAndEstablishmentId(studentId, establishmentId).orElseThrow();
		entity.changeStatus(status);
		return toDomain(jpaRepository.saveAndFlush(entity));
	}

	@Override
	@Transactional(readOnly = true)
	public boolean hasActiveEnrollment(UUID studentId, UUID establishmentId) {
		return jpaRepository.countActiveEnrollments(studentId, establishmentId) > 0;
	}

	@Override
	@Transactional(readOnly = true)
	public List<Student> findActiveByEstablishmentIdAndIds(UUID establishmentId, List<UUID> studentIds) {
		if (studentIds.isEmpty()) {
			return List.of();
		}
		return jpaRepository.findAllByEstablishmentIdAndIdInAndEnabledTrue(establishmentId, studentIds)
			.stream().map(this::toDomain).toList();
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<Student> findByIdAndEstablishmentId(UUID studentId, UUID establishmentId) {
		return jpaRepository.findByIdAndEstablishmentIdAndEnabledTrue(studentId, establishmentId).map(this::toDomain);
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<Student> findIncludingArchivedByIdAndEstablishmentId(UUID studentId, UUID establishmentId) {
		return jpaRepository.findByIdAndEstablishmentId(studentId, establishmentId).map(this::toDomain);
	}

	@Override
	@Transactional
	public Student updateProfile(UUID studentId, UUID establishmentId, String firstName, String lastName) {
		StudentEntity entity = jpaRepository.findByIdAndEstablishmentIdAndEnabledTrue(studentId, establishmentId)
			.orElseThrow();
		entity.updateProfile(firstName, lastName);
		return toDomain(entity);
	}

	@Override
	@Transactional
	public Student archive(UUID studentId, UUID establishmentId) {
		StudentEntity entity = jpaRepository.findByIdAndEstablishmentIdAndEnabledTrue(studentId, establishmentId)
			.orElseThrow();
		entity.archive();
		return toDomain(entity);
	}

    @Override @Transactional
    public Student save(UUID school,String firstName,String lastName,java.time.LocalDate birth,String notes) {
        var entity=new StudentEntity(school,nextStudentNumber(school),firstName,lastName);
        entity.setDateOfBirth(birth);entity.setHealthNotes(notes);return toDomain(jpaRepository.saveAndFlush(entity));
    }
    @Override @Transactional
    public Student updateProfile(UUID id,UUID school,String firstName,String lastName,java.time.LocalDate birth,String notes) {
        var entity=jpaRepository.findByIdAndEstablishmentIdAndEnabledTrue(id,school).orElseThrow();
        entity.updateProfile(firstName,lastName);entity.setDateOfBirth(birth);entity.setHealthNotes(notes);return toDomain(entity);
    }
	@Override
	@Transactional(readOnly = true)
	public boolean isEnrolledInOpenYear(UUID studentId, UUID establishmentId, java.time.LocalDate today) {
		return jpaRepository.countOpenYearEnrollments(studentId, establishmentId, today) > 0;
	}

	@Override
	@Transactional
	public Student save(UUID establishmentId, String firstName, String lastName, java.time.LocalDate dateOfBirth,
		String healthNotes, StudentCivilStatus civilStatus) {
		var entity = new StudentEntity(establishmentId, nextStudentNumber(establishmentId), firstName, lastName);
		entity.setDateOfBirth(dateOfBirth);
		entity.setHealthNotes(healthNotes);
		entity.setCivilStatus(civilStatus);
		return toDomain(jpaRepository.saveAndFlush(entity));
	}

	@Override
	@Transactional
	public Student updateProfile(UUID studentId, UUID establishmentId, String firstName, String lastName,
		java.time.LocalDate dateOfBirth, String healthNotes, StudentCivilStatus civilStatus) {
		var entity = jpaRepository.findByIdAndEstablishmentIdAndEnabledTrue(studentId, establishmentId).orElseThrow();
		entity.updateProfile(firstName, lastName);
		entity.setDateOfBirth(dateOfBirth);
		entity.setHealthNotes(healthNotes);
		entity.setCivilStatus(civilStatus);
		return toDomain(jpaRepository.saveAndFlush(entity));
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<UUID> findIdByNationalStudentNumber(UUID establishmentId, String nationalStudentNumber) {
		return jpaRepository.findIdByNationalStudentNumber(establishmentId, nationalStudentNumber);
	}

	private Student toDomain(StudentEntity entity) {
		return new Student(entity.getId(), entity.getEstablishmentId(), entity.getStudentNumber(),
			entity.getFirstName(), entity.getLastName(), entity.getDateOfBirth(), entity.isEnabled(), entity.getCreatedAt(), entity.getUpdatedAt(), entity.getHealthNotes(),
			entity.getStatus(), entity.getCivilStatus());
	}

	private String nextStudentNumber(UUID establishmentId) {
		String studentNumber;
		do {
			studentNumber = String.format(Locale.ROOT, "STU-%08d", jpaRepository.nextStudentNumber());
		} while (jpaRepository.existsByEstablishmentIdAndStudentNumber(establishmentId, studentNumber));
		return studentNumber;
	}
}
