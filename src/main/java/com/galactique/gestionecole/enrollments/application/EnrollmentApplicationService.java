package com.galactique.gestionecole.enrollments.application;

import java.util.List;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.enrollments.domain.ClassroomAssignmentCandidate;
import com.galactique.gestionecole.enrollments.domain.ClassroomAssignmentCandidateRepository;
import com.galactique.gestionecole.shared.ResultPage;
import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.schoolclasses.application.AcademicCalendarAccessDeniedException;
import com.galactique.gestionecole.schoolclasses.application.AcademicCalendarNotFoundException;
import com.galactique.gestionecole.schoolclasses.application.SchoolCatalogAccessDeniedException;
import com.galactique.gestionecole.schoolclasses.application.SchoolCatalogNotFoundException;
import com.galactique.gestionecole.schoolclasses.application.SchoolCatalogApplicationService;
import com.galactique.gestionecole.schoolclasses.application.SchoolCalendarApplicationService;
import com.galactique.gestionecole.schoolclasses.domain.Classroom;
import com.galactique.gestionecole.students.application.CreateStudentCommand;
import com.galactique.gestionecole.students.application.StudentAccessDeniedException;
import com.galactique.gestionecole.students.application.StudentApplicationService;
import com.galactique.gestionecole.students.application.StudentNotFoundException;
import com.galactique.gestionecole.students.application.StudentStatusService;
import com.galactique.gestionecole.students.domain.Student;
import com.galactique.gestionecole.enrollments.domain.Enrollment;
import com.galactique.gestionecole.enrollments.domain.EnrollmentRepository;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.licenses.domain.LicenseFeature;
import com.galactique.gestionecole.subscriptions.application.SubscriptionQuotaService;

@Service
public class EnrollmentApplicationService {
	private final EnrollmentRepository enrollmentRepository;
	private final StudentApplicationService studentApplicationService;
	private final SchoolCalendarApplicationService schoolCalendarApplicationService;
	private final SchoolCatalogApplicationService schoolCatalogApplicationService;
	private final EnrollmentFeeChargeGateway enrollmentFeeChargeGateway;
	private final LicenseApplicationService licenseApplicationService;
	private final StudentStatusService studentStatuses;
	private final SubscriptionQuotaService subscriptionQuotas;
	private final ClassroomAssignmentCandidateRepository rosters;

	public EnrollmentApplicationService(EnrollmentRepository enrollmentRepository,
		StudentApplicationService studentApplicationService,
		SchoolCalendarApplicationService schoolCalendarApplicationService,
		SchoolCatalogApplicationService schoolCatalogApplicationService,
		EnrollmentFeeChargeGateway enrollmentFeeChargeGateway,
		LicenseApplicationService licenseApplicationService, StudentStatusService studentStatuses,
		SubscriptionQuotaService subscriptionQuotas, ClassroomAssignmentCandidateRepository rosters) {
		this.rosters = rosters;
		this.subscriptionQuotas = subscriptionQuotas;
		this.studentStatuses = studentStatuses;
		this.enrollmentRepository = enrollmentRepository;
		this.studentApplicationService = studentApplicationService;
		this.schoolCalendarApplicationService = schoolCalendarApplicationService;
		this.schoolCatalogApplicationService = schoolCatalogApplicationService;
		this.enrollmentFeeChargeGateway = enrollmentFeeChargeGateway;
		this.licenseApplicationService = licenseApplicationService;
	}

	@Transactional(readOnly = true)
	public List<Enrollment> findAll(UUID establishmentId, UUID academicYearId, EmployeeActor actor) {
		validateAcademicYear(establishmentId, academicYearId, actor);
		return enrollmentRepository.findAllByEstablishmentIdAndAcademicYearId(establishmentId, academicYearId);
	}

	@Transactional(readOnly = true)
	public List<Student> findStudentsByClass(UUID establishmentId, UUID academicYearId,
		UUID schoolClassId, EmployeeActor actor) {
		return findStudentsByClass(establishmentId, academicYearId, schoolClassId, null, actor);
	}

	@Transactional(readOnly = true)
	public List<Student> findStudentsByClass(UUID establishmentId, UUID academicYearId,
		UUID schoolClassId, UUID classroomId, EmployeeActor actor) {
		validateAcademicYear(establishmentId, academicYearId, actor);
		try {
			schoolCatalogApplicationService.findClassInYear(establishmentId, academicYearId, schoolClassId, actor);
			if (classroomId != null) {
				schoolCatalogApplicationService.findClassroom(establishmentId, academicYearId, schoolClassId, classroomId, actor);
			}
		} catch (SchoolCatalogNotFoundException exception) {
			throw new EnrollmentNotFoundException();
		} catch (SchoolCatalogAccessDeniedException exception) {
			throw new EnrollmentAccessDeniedException();
		}
		List<UUID> studentIds = enrollmentRepository.findActiveByClass(establishmentId, academicYearId, schoolClassId, classroomId)
			.stream().map(Enrollment::studentId).toList();
		if (studentIds.isEmpty()) {
			return List.of();
		}
		try {
			var students = studentApplicationService.findActiveByIds(establishmentId, studentIds, actor).stream()
				.collect(java.util.stream.Collectors.toMap(Student::id, java.util.function.Function.identity()));
			// Ordre des inscriptions ; un élève archivé reste absent de la liste.
			return studentIds.stream().map(students::get).filter(java.util.Objects::nonNull).toList();
		} catch (StudentNotFoundException exception) {
			return List.of();
		} catch (StudentAccessDeniedException exception) {
			throw new EnrollmentAccessDeniedException();
		}
	}

	/** Élèves actifs d’une classe, recherchés et paginés par la base. */
	@Transactional(readOnly = true)
	public ResultPage<ClassroomAssignmentCandidate> searchStudentsByClass(UUID establishmentId, UUID academicYearId,
		UUID schoolClassId, String search, UUID classroomId, boolean withoutClassroom, int page, int size, EmployeeActor actor) {
		if (!ResultPage.accepts(page, size, search)) {
			throw new IllegalArgumentException("Invalid page, size or search");
		}
		validateAcademicYear(establishmentId, academicYearId, actor);
		try {
			schoolCatalogApplicationService.findClassInYear(establishmentId, academicYearId, schoolClassId, actor);
		} catch (SchoolCatalogNotFoundException exception) {
			throw new EnrollmentNotFoundException();
		} catch (SchoolCatalogAccessDeniedException exception) {
			throw new EnrollmentAccessDeniedException();
		}
		var result = rosters.findClassCandidates(establishmentId, academicYearId, schoolClassId,
			search == null || search.isBlank() ? null : search.strip(), withoutClassroom, classroomId, page, size);
		return new ResultPage<>(result.content(), page, size, result.totalElements());
	}

	@Transactional(readOnly = true)
	public List<Enrollment> findEnrollmentsByClass(UUID establishmentId, UUID academicYearId,
		UUID schoolClassId, EmployeeActor actor) {
		validateAcademicYear(establishmentId, academicYearId, actor);
		try {
			schoolCatalogApplicationService.findClassInYear(establishmentId, academicYearId, schoolClassId, actor);
		} catch (SchoolCatalogNotFoundException exception) {
			throw new EnrollmentNotFoundException();
		} catch (SchoolCatalogAccessDeniedException exception) {
			throw new EnrollmentAccessDeniedException();
		}
		return enrollmentRepository.findAllByEstablishmentIdAndAcademicYearIdAndSchoolClassId(
			establishmentId, academicYearId, schoolClassId).stream().filter(Enrollment::active).toList();
	}

	@Transactional(readOnly = true)
	public Enrollment findEnrollmentForAttendanceHistory(UUID establishmentId, UUID academicYearId,
		UUID studentId, EmployeeActor actor) {
		try {
			schoolCalendarApplicationService.findYearForAttendanceHistory(establishmentId, academicYearId, actor);
			studentApplicationService.findIncludingArchived(establishmentId, studentId, actor);
			return enrollmentRepository.findByEstablishmentIdAndAcademicYearIdAndStudentId(
				establishmentId, academicYearId, studentId).orElseThrow(EnrollmentNotFoundException::new);
		} catch (AcademicCalendarNotFoundException | StudentNotFoundException exception) {
			throw new EnrollmentNotFoundException();
		} catch (AcademicCalendarAccessDeniedException | StudentAccessDeniedException exception) {
			throw new EnrollmentAccessDeniedException();
		}
	}

	@Transactional(readOnly = true)
	public Enrollment findEnrollmentForGuardian(UUID establishmentId, UUID academicYearId, UUID studentId) {
		return enrollmentRepository.findByEstablishmentIdAndAcademicYearIdAndStudentId(
			establishmentId, academicYearId, studentId).orElseThrow(EnrollmentNotFoundException::new);
	}

	/** Une présence saisie avant une annulation reste rattachée à l’ancienne inscription. */
	@Transactional(readOnly = true)
	public List<UUID> findEnrollmentIdsForStudent(Enrollment enrollment) {
		return enrollmentRepository.findAllByStudent(enrollment.establishmentId(), enrollment.academicYearId(),
			enrollment.studentId()).stream().map(Enrollment::id).toList();
	}

	/** Situation de règlement des élèves de l’année, vide sans licence de gestion des frais. */
	@Transactional(readOnly = true)
	public java.util.Map<UUID, EnrollmentPaymentStatus> findPaymentStatuses(UUID establishmentId, UUID academicYearId, EmployeeActor actor) {
		validateAcademicYear(establishmentId, academicYearId, actor);
		return enrollmentFeeChargeGateway.paymentStatuses(establishmentId, academicYearId);
	}

	@Transactional
	public Enrollment create(UUID establishmentId, UUID academicYearId, CreateEnrollmentCommand command,
		EmployeeActor actor) {
		return create(establishmentId, academicYearId, command, false, null, actor);
	}

	/** Crée l’élève et l’inscrit : si l’affectation échoue, aucun dossier n’est conservé. */
	@Transactional
	public Enrollment createWithNewStudent(UUID establishmentId, UUID academicYearId, CreateStudentCommand newStudent,
		CreateEnrollmentCommand command, EmployeeActor actor) {
		validateAcademicYear(establishmentId, academicYearId, actor);
		UUID studentId;
		try {
			studentId = studentApplicationService.create(establishmentId, newStudent, actor).id();
		} catch (StudentNotFoundException exception) {
			throw new EnrollmentNotFoundException();
		} catch (StudentAccessDeniedException exception) {
			throw new EnrollmentAccessDeniedException();
		}
		return create(establishmentId, academicYearId, new CreateEnrollmentCommand(studentId, command.schoolClassId(),
			command.classroomId(), command.financialSelections()), false, null, actor);
	}

	/**
	 * Inscription issue d’un import, reconnaissable à {@code advanceAccepted}.
	 *
	 * @param classroomId null pour inscrire l’élève dans sa classe sans salle, à affecter plus tard
	 */
	@Transactional
	public Enrollment createImported(UUID establishmentId, UUID academicYearId, UUID studentId, UUID schoolClassId,
		UUID classroomId, String deferralApprovalReason, EmployeeActor actor) {
		return create(establishmentId, academicYearId,
			new CreateEnrollmentCommand(studentId, schoolClassId, classroomId, List.of()), true, deferralApprovalReason, actor);
	}

	private Enrollment create(UUID establishmentId, UUID academicYearId, CreateEnrollmentCommand command,
		boolean imported, String deferralApprovalReason, EmployeeActor actor) {
		validateAcademicYear(establishmentId, academicYearId, actor);
		Classroom classroom;
		try {
			schoolCalendarApplicationService.lockYearForEnrollment(establishmentId, academicYearId, actor);
			studentApplicationService.findById(establishmentId, command.studentId(), actor);
			studentStatuses.activateForEnrollment(establishmentId, command.studentId(), actor.username());
			if (imported && command.classroomId() == null) {
				schoolCatalogApplicationService.findClassInYear(establishmentId, academicYearId, command.schoolClassId(), actor);
				classroom = null;
			} else {
				classroom = schoolCatalogApplicationService.resolveEnrollmentClassroom(establishmentId, academicYearId,
					command.schoolClassId(), command.classroomId(), actor);
			}
		} catch (StudentNotFoundException | AcademicCalendarNotFoundException | SchoolCatalogNotFoundException exception) {
			throw new EnrollmentNotFoundException();
		} catch (StudentAccessDeniedException | AcademicCalendarAccessDeniedException
			| SchoolCatalogAccessDeniedException exception) {
			throw new EnrollmentAccessDeniedException();
		}
		if (enrollmentRepository.existsActiveByStudentIdAndAcademicYearId(command.studentId(), academicYearId)) {
			throw new EnrollmentConflictException();
		}
		if (!imported) {
			// Un import contrôle le quota une seule fois, pour tout le fichier.
			subscriptionQuotas.requireEnrollmentCapacity(establishmentId, academicYearId, command.studentId());
		}
		if (classroom != null) {
			ensureClassroomCapacity(classroom);
		}
		try {
			Enrollment enrollment = enrollmentRepository.save(establishmentId, command.studentId(), academicYearId,
				command.schoolClassId(), classroom == null ? null : classroom.id(), imported, actor.username());
			enrollmentFeeChargeGateway.applyFees(enrollment, command.financialSelections(), deferralApprovalReason, actor);
			return enrollment;
		} catch (DataIntegrityViolationException exception) {
			throw new EnrollmentConflictException();
		}
	}

	@Transactional
	public Enrollment changeClassroom(UUID establishmentId, UUID academicYearId, UUID enrollmentId,
		UUID classroomId, EmployeeActor actor) {
		validateAcademicYear(establishmentId, academicYearId, actor);
		Enrollment enrollment = enrollmentRepository.findById(establishmentId, academicYearId, enrollmentId)
			.orElseThrow(EnrollmentNotFoundException::new);
        if (!enrollment.active()) { throw new EnrollmentConflictException(); }
		try {
			studentApplicationService.findById(establishmentId, enrollment.studentId(), actor);
			var classroom = schoolCatalogApplicationService.resolveEnrollmentClassroom(establishmentId, academicYearId,
				enrollment.schoolClassId(), classroomId, actor);
            enrollment = enrollmentRepository.findActiveForUpdate(establishmentId,academicYearId,enrollmentId)
                .orElseThrow(EnrollmentConflictException::new);
			if (!classroom.id().equals(enrollment.classroomId())) {
				ensureClassroomCapacity(classroom);
			}
			return enrollmentRepository.updateClassroom(enrollment, classroom.id());
		} catch (StudentNotFoundException | SchoolCatalogNotFoundException exception) {
			throw new EnrollmentNotFoundException();
		} catch (StudentAccessDeniedException | SchoolCatalogAccessDeniedException exception) {
			throw new EnrollmentAccessDeniedException();
		}
	}

	/** @param repeating null efface l’information */
	@Transactional
	public Enrollment changeRepeating(UUID establishmentId, UUID academicYearId, UUID enrollmentId, Boolean repeating,
		EmployeeActor actor) {
		validateAcademicYear(establishmentId, academicYearId, actor);
		Enrollment enrollment = enrollmentRepository.findById(establishmentId, academicYearId, enrollmentId)
			.orElseThrow(EnrollmentNotFoundException::new);
		if (!enrollment.active()) {
			throw new EnrollmentConflictException();
		}
		return enrollmentRepository.updateRepeating(enrollment, repeating);
	}

	private void ensureClassroomCapacity(Classroom classroom) {
		if (enrollmentRepository.countByClassroomId(classroom.id()) >= classroom.maxStudents()) {
			throw new EnrollmentClassroomCapacityException();
		}
	}

	private void validateAcademicYear(UUID establishmentId, UUID academicYearId, EmployeeActor actor) {
		if (!licenseApplicationService.canAccessFeature(establishmentId, LicenseFeature.STUDENT_RECORDS,
			java.time.Instant.now())) {
			throw new EnrollmentAccessDeniedException();
		}
		try {
			schoolCalendarApplicationService.findYear(establishmentId, academicYearId, actor);
		} catch (AcademicCalendarNotFoundException exception) {
			throw new EnrollmentNotFoundException();
		} catch (AcademicCalendarAccessDeniedException exception) {
			throw new EnrollmentAccessDeniedException();
		}
	}
}
