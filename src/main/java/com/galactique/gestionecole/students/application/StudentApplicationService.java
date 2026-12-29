package com.galactique.gestionecole.students.application;

import java.util.List;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.employees.application.EmployeeAccessDeniedException;
import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.employees.application.EmployeeApplicationService;
import com.galactique.gestionecole.establishments.domain.Establishment;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.licenses.domain.LicenseFeature;
import com.galactique.gestionecole.students.domain.Student;
import com.galactique.gestionecole.students.domain.StudentCivilStatus;
import com.galactique.gestionecole.students.domain.StudentPage;
import com.galactique.gestionecole.students.domain.StudentRepository;
import com.galactique.gestionecole.students.domain.StudentStatus;
import com.galactique.gestionecole.students.domain.StudentStatusChange;

@Service
public class StudentApplicationService {
	private static final int MAX_PAGE_SIZE = 100;
	private static final int MAX_SEARCH_LENGTH = 100;

	private final StudentRepository studentRepository;
	private final EmployeeApplicationService employeeApplicationService;
	private final LicenseApplicationService licenseApplicationService;
	private final StudentStatusService statuses;

	public StudentApplicationService(
		StudentRepository studentRepository,
		EmployeeApplicationService employeeApplicationService,
		LicenseApplicationService licenseApplicationService, StudentStatusService statuses) {
		this.studentRepository = studentRepository;
		this.employeeApplicationService = employeeApplicationService;
		this.licenseApplicationService = licenseApplicationService;
		this.statuses = statuses;
	}

	@Transactional
	public Student create(UUID establishmentId, CreateStudentCommand command, EmployeeActor actor) {
		requireAccessibleEstablishment(establishmentId, actor);
		requireAvailableNationalNumber(establishmentId, null, command.civilStatus());
		try {
			Student student = studentRepository.save(establishmentId, command.firstName(), command.lastName(), command.dateOfBirth(), normalizeHealth(command.healthNotes()), command.civilStatus());
			statuses.recordCreation(student, actor.username());
			return student;
		} catch (DataIntegrityViolationException exception) {
			throw new StudentConflictException();
		}
	}

	@Transactional(readOnly = true)
	public List<Student> findAll(UUID establishmentId, EmployeeActor actor) {
		requireAccessibleEstablishment(establishmentId, actor);
		return studentRepository.findAllByEstablishmentId(establishmentId);
	}

	@Transactional(readOnly = true)
	public StudentPage findPage(UUID establishmentId, String search, int page, int size, EmployeeActor actor) {
		return findPage(establishmentId, search, null, page, size, actor);
	}

	/** Sans statut, la page contient tous les dossiers non archivés. */
	@Transactional(readOnly = true)
	public StudentPage findPage(UUID establishmentId, String search, StudentStatus status, int page, int size,
		EmployeeActor actor) {
		requireAccessibleEstablishment(establishmentId, actor);
		if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
			throw new InvalidStudentPageException();
		}
		if (search != null && search.strip().length() > MAX_SEARCH_LENGTH) {
			throw new InvalidStudentPageException();
		}
		if (status != null) {
			return studentRepository.findPageByStatus(establishmentId, status,
				search == null || search.isBlank() ? null : search.strip(), page, size);
		}
		if (search == null || search.isBlank()) {
			return studentRepository.findPageByEstablishmentId(establishmentId, page, size);
		}
		return studentRepository.searchByEstablishmentId(establishmentId, search.strip(), page, size);
	}

	@Transactional(readOnly = true)
	public Student findById(UUID establishmentId, UUID studentId, EmployeeActor actor) {
		return findActiveStudent(establishmentId, studentId, actor);
	}

	@Transactional(readOnly = true)
	public List<Student> findActiveByIds(UUID establishmentId, List<UUID> studentIds, EmployeeActor actor) {
		requireAccessibleEstablishment(establishmentId, actor);
		return studentRepository.findActiveByEstablishmentIdAndIds(establishmentId, studentIds);
	}

	@Transactional(readOnly = true)
	public Student findIncludingArchived(UUID establishmentId, UUID studentId, EmployeeActor actor) {
		requireAccessibleEstablishment(establishmentId, actor);
		return studentRepository.findIncludingArchivedByIdAndEstablishmentId(studentId, establishmentId)
			.orElseThrow(StudentNotFoundException::new);
	}

	/** Fiche complète d'un enfant ; l'appelant a déjà vérifié le lien du tuteur avec l'élève. */
	@Transactional(readOnly = true)
	public Student findForGuardian(UUID establishmentId, UUID studentId) {
		return studentRepository.findByIdAndEstablishmentId(studentId, establishmentId)
			.orElseThrow(StudentNotFoundException::new);
	}

	private Student findActiveStudent(UUID establishmentId, UUID studentId, EmployeeActor actor) {
		requireAccessibleEstablishment(establishmentId, actor);
		return studentRepository.findByIdAndEstablishmentId(studentId, establishmentId)
			.filter(Student::enabled)
			.orElseThrow(StudentNotFoundException::new);
	}

	@Transactional
	public Student update(UUID establishmentId, UUID studentId, UpdateStudentCommand command, EmployeeActor actor) {
		Student current = findActiveStudent(establishmentId, studentId, actor);
		String firstName = command.firstName() == null ? current.firstName() : command.firstName();
		String lastName = command.lastName() == null ? current.lastName() : command.lastName();
		StudentCivilStatus civilStatus = current.civilStatus().merge(command.gender(), command.placeOfBirth(),
			command.nationalStudentNumber());
		requireAvailableNationalNumber(establishmentId, studentId, civilStatus);
		return studentRepository.updateProfile(studentId, establishmentId, firstName, lastName,
			command.dateOfBirth() == null ? current.dateOfBirth() : command.dateOfBirth(),
            command.healthNotes() == null ? current.healthNotes() : normalizeHealth(command.healthNotes()), civilStatus);
	}

	@Transactional
	public void archive(UUID establishmentId, UUID studentId, EmployeeActor actor) {
		findActiveStudent(establishmentId, studentId, actor);
		statuses.archive(establishmentId, studentId, actor.username());
	}

	/** Change le statut d'une fiche, y compris archivée pour permettre sa réintégration. */
	@Transactional
	public Student changeStatus(UUID establishmentId, UUID studentId, ChangeStudentStatusCommand command,
		EmployeeActor actor) {
		requireAccessibleEstablishment(establishmentId, actor);
		return statuses.change(establishmentId, studentId, command, actor.username());
	}

	@Transactional(readOnly = true)
	public List<StudentStatusChange> findStatusHistory(UUID establishmentId, UUID studentId, EmployeeActor actor) {
		findIncludingArchived(establishmentId, studentId, actor);
		return statuses.findHistory(establishmentId, studentId);
	}

	private void requireAvailableNationalNumber(UUID establishmentId, UUID studentId, StudentCivilStatus civilStatus) {
		if (civilStatus.nationalStudentNumber() == null) {
			return;
		}
		studentRepository.findIdByNationalStudentNumber(establishmentId, civilStatus.nationalStudentNumber())
			.filter(owner -> !owner.equals(studentId)).ifPresent(owner -> {
				throw new StudentConflictException("NATIONAL_STUDENT_NUMBER_TAKEN",
					"National student number is already used by another student of this establishment");
			});
	}

    private String normalizeHealth(String notes) {
        if(notes!=null && notes.length()>4000) { throw new IllegalArgumentException("Health notes must not exceed 4000 characters"); }
        return notes==null || notes.isBlank()?null:notes.strip();
    }
	private Establishment requireAccessibleEstablishment(UUID establishmentId, EmployeeActor actor) {
		if (!licenseApplicationService.canAccessFeature(establishmentId, LicenseFeature.STUDENT_RECORDS,
			java.time.Instant.now())) {
			throw new StudentAccessDeniedException();
		}
		List<Establishment> accessibleEstablishments;
		try {
			accessibleEstablishments = employeeApplicationService.findEstablishments(actor);
		} catch (EmployeeAccessDeniedException exception) {
			throw new StudentAccessDeniedException();
		}
		return accessibleEstablishments.stream()
			.filter(Establishment::enabled)
			.filter(establishment -> establishment.id().equals(establishmentId))
			.findFirst()
			.orElseThrow(StudentNotFoundException::new);
	}
}
