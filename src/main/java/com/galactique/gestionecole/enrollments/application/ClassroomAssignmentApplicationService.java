package com.galactique.gestionecole.enrollments.application;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.enrollments.domain.ClassroomAssignmentCandidate;
import com.galactique.gestionecole.enrollments.domain.ClassroomAssignmentCandidatePage;
import com.galactique.gestionecole.enrollments.domain.ClassroomAssignmentCandidateRepository;
import com.galactique.gestionecole.enrollments.domain.Enrollment;
import com.galactique.gestionecole.enrollments.domain.EnrollmentRepository;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.licenses.domain.LicenseFeature;
import com.galactique.gestionecole.schoolclasses.application.AcademicCalendarAccessDeniedException;
import com.galactique.gestionecole.schoolclasses.application.AcademicCalendarNotFoundException;
import com.galactique.gestionecole.schoolclasses.application.SchoolCalendarApplicationService;
import com.galactique.gestionecole.schoolclasses.application.SchoolCatalogAccessDeniedException;
import com.galactique.gestionecole.schoolclasses.application.SchoolCatalogApplicationService;
import com.galactique.gestionecole.schoolclasses.application.SchoolCatalogNotFoundException;
import com.galactique.gestionecole.schoolclasses.domain.Classroom;
import com.galactique.gestionecole.students.application.StudentAccessDeniedException;
import com.galactique.gestionecole.students.application.StudentApplicationService;

/**
 * Rattache à une salle des élèves déjà inscrits dans sa classe. Aucune inscription, créance ni
 * paiement n'est créé : seule la salle de l'inscription active change, comme avec le PATCH unitaire.
 */
@Service
public class ClassroomAssignmentApplicationService {
	public static final int MAX_BATCH_SIZE = 100;
	private static final int MAX_PAGE_SIZE = 100;
	private static final int MAX_SEARCH_LENGTH = 100;

	public enum IneligibilityCode { BLOCKING_FEE_UNPAID, NOT_ENROLLED_IN_CLASS, ENROLLED_IN_OTHER_CLASS }

	public record Candidate(ClassroomAssignmentCandidate student, boolean eligible, IneligibilityCode ineligibilityCode,
		ClassroomAssignmentPaymentGateway.PaymentEligibility paymentEligibility) {
	}

	public record CandidatePage(List<Candidate> content, int page, int size, long totalElements) {
	}

	public enum AssignmentStatus { ASSIGNED, UNCHANGED }

	public record Assignment(UUID studentId, UUID enrollmentId, UUID previousClassroomId, AssignmentStatus status) {
	}

	public record AssignmentResult(UUID schoolClassId, UUID classroomId, int assignedCount, int unchangedCount,
		long occupiedSeats, long remainingSeats, List<Assignment> assignments) {
	}

	private final EnrollmentRepository enrollments;
	private final ClassroomAssignmentCandidateRepository candidates;
	private final StudentApplicationService students;
	private final SchoolCalendarApplicationService calendar;
	private final SchoolCatalogApplicationService catalog;
	private final LicenseApplicationService licenses;
	private final ClassroomAssignmentPaymentGateway payments;

	public ClassroomAssignmentApplicationService(EnrollmentRepository enrollments,
		ClassroomAssignmentCandidateRepository candidates, StudentApplicationService students,
		SchoolCalendarApplicationService calendar, SchoolCatalogApplicationService catalog,
		LicenseApplicationService licenses, ClassroomAssignmentPaymentGateway payments) {
		this.enrollments = enrollments;
		this.candidates = candidates;
		this.students = students;
		this.calendar = calendar;
		this.catalog = catalog;
		this.licenses = licenses;
		this.payments = payments;
	}

	/**
	 * Sans {@code studentIds} : inscriptions actives de la classe, paginées en base. Avec
	 * {@code studentIds} : exactement ces élèves, quelle que soit leur situation.
	 */
	@Transactional(readOnly = true)
	public CandidatePage findCandidates(UUID establishmentId, UUID academicYearId, UUID schoolClassId, String search,
		boolean withoutClassroomOnly, List<UUID> studentIds, int page, int size, EmployeeActor actor) {
		if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
			throw new ClassroomAssignmentValidationException("Invalid page or size");
		}
		String normalizedSearch = search == null || search.isBlank() ? null : search.strip();
		if (normalizedSearch != null && normalizedSearch.length() > MAX_SEARCH_LENGTH) {
			throw new ClassroomAssignmentValidationException("Search is too long");
		}
		validateYear(establishmentId, academicYearId, actor);
		requireClass(establishmentId, academicYearId, schoolClassId, actor);
		ClassroomAssignmentCandidatePage rows;
		if (studentIds == null || studentIds.isEmpty()) {
			rows = candidates.findClassCandidates(establishmentId, academicYearId, schoolClassId, normalizedSearch,
				withoutClassroomOnly, null, page, size);
		} else {
			List<UUID> requested = distinct(studentIds);
			requireActiveStudents(establishmentId, requested, actor);
			List<ClassroomAssignmentCandidate> all = candidates.findStudents(establishmentId, academicYearId, requested);
			int from = (int) Math.min((long) page * size, all.size());
			rows = new ClassroomAssignmentCandidatePage(all.subList(from, Math.min(from + size, all.size())), page, size,
				all.size());
		}
		List<UUID> enrolledHere = rows.content().stream()
			.filter(row -> schoolClassId.equals(row.schoolClassId())).map(ClassroomAssignmentCandidate::studentId).toList();
		var eligibilities = payments.evaluate(establishmentId, academicYearId, enrolledHere);
		List<Candidate> content = rows.content().stream().map(row -> {
			var eligibility = eligibilities.get(row.studentId());
			IneligibilityCode code;
			if (row.enrollmentId() == null) {
				code = IneligibilityCode.NOT_ENROLLED_IN_CLASS;
			} else if (!schoolClassId.equals(row.schoolClassId())) {
				code = IneligibilityCode.ENROLLED_IN_OTHER_CLASS;
			} else if (eligibility != null && eligibility.blocked()) {
				code = IneligibilityCode.BLOCKING_FEE_UNPAID;
			} else {
				code = null;
			}
			return new Candidate(row, code == null, code, eligibility);
		}).toList();
		return new CandidatePage(content, rows.page(), rows.size(), rows.totalElements());
	}

	/**
	 * Tout ou rien. Le verrou de classe pris par {@code resolveEnrollmentClassroom} sérialise ce lot avec
	 * les inscriptions et changements de salle concurrents de la même classe ; les inscriptions visées
	 * sont ensuite verrouillées dans l'ordre de leurs identifiants.
	 *
	 * @param includeFinancialDetails expose les frais bloquants dans le refus, réservé à {@code can_tuition_read}
	 */
	@Transactional
	public AssignmentResult assign(UUID establishmentId, UUID academicYearId, UUID schoolClassId, UUID classroomId,
		List<UUID> studentIds, boolean includeFinancialDetails, EmployeeActor actor) {
		List<UUID> requested = distinct(studentIds);
		if (requested.isEmpty() || requested.size() != studentIds.size() || requested.size() > MAX_BATCH_SIZE) {
			throw new ClassroomAssignmentValidationException("studentIds must contain 1 to 100 distinct identifiers");
		}
		validateYear(establishmentId, academicYearId, actor);
		Classroom classroom;
		try {
			classroom = catalog.resolveEnrollmentClassroom(establishmentId, academicYearId, schoolClassId, classroomId,
				actor);
		} catch (SchoolCatalogNotFoundException exception) {
			throw new EnrollmentNotFoundException();
		} catch (SchoolCatalogAccessDeniedException exception) {
			throw new EnrollmentAccessDeniedException();
		}
		requireActiveStudents(establishmentId, requested, actor);

		Map<UUID, Enrollment> byStudent = new HashMap<>();
		enrollments.findActiveForUpdateByStudentIds(establishmentId, academicYearId, requested)
			.forEach(enrollment -> byStudent.put(enrollment.studentId(), enrollment));
		List<UUID> notEnrolled = requested.stream().filter(id -> !byStudent.containsKey(id)).toList();
		if (!notEnrolled.isEmpty()) {
			throw ClassroomAssignmentRejectedException.notEnrolled(notEnrolled);
		}
		List<UUID> otherClass = requested.stream()
			.filter(id -> !schoolClassId.equals(byStudent.get(id).schoolClassId())).toList();
		if (!otherClass.isEmpty()) {
			throw ClassroomAssignmentRejectedException.enrolledInOtherClass(otherClass);
		}
		List<Enrollment> moving = requested.stream().map(byStudent::get)
			.filter(enrollment -> !classroom.id().equals(enrollment.classroomId())).toList();

		var eligibilities = payments.evaluate(establishmentId, academicYearId,
			moving.stream().map(Enrollment::studentId).toList());
		List<ClassroomAssignmentRejectedException.BlockedStudent> blocked = new ArrayList<>();
		for (Enrollment enrollment : moving) {
			var eligibility = eligibilities.get(enrollment.studentId());
			if (eligibility != null && eligibility.blocked()) {
				blocked.add(new ClassroomAssignmentRejectedException.BlockedStudent(enrollment.studentId(),
					includeFinancialDetails ? eligibility.blockingFees() : null));
			}
		}
		if (!blocked.isEmpty()) {
			throw ClassroomAssignmentRejectedException.blockingFeeUnpaid(blocked);
		}

		long occupied = enrollments.countByClassroomId(classroom.id());
		long remaining = Math.max(0, classroom.maxStudents() - occupied);
		if (moving.size() > remaining) {
			throw ClassroomAssignmentRejectedException.capacityExceeded(remaining, moving.size());
		}

		List<Assignment> assignments = new ArrayList<>();
		for (UUID studentId : requested) {
			Enrollment enrollment = byStudent.get(studentId);
			if (classroom.id().equals(enrollment.classroomId())) {
				assignments.add(new Assignment(studentId, enrollment.id(), enrollment.classroomId(),
					AssignmentStatus.UNCHANGED));
			} else {
				enrollments.updateClassroom(enrollment, classroom.id());
				assignments.add(new Assignment(studentId, enrollment.id(), enrollment.classroomId(),
					AssignmentStatus.ASSIGNED));
			}
		}
		long occupiedAfter = occupied + moving.size();
		return new AssignmentResult(schoolClassId, classroom.id(), moving.size(), requested.size() - moving.size(),
			occupiedAfter, Math.max(0, classroom.maxStudents() - occupiedAfter), List.copyOf(assignments));
	}

	private void requireActiveStudents(UUID establishmentId, List<UUID> studentIds, EmployeeActor actor) {
		try {
			if (students.findActiveByIds(establishmentId, studentIds, actor).size() != studentIds.size()) {
				throw new EnrollmentNotFoundException();
			}
		} catch (StudentAccessDeniedException exception) {
			throw new EnrollmentAccessDeniedException();
		}
	}

	private void requireClass(UUID establishmentId, UUID academicYearId, UUID schoolClassId, EmployeeActor actor) {
		try {
			catalog.findClassInYear(establishmentId, academicYearId, schoolClassId, actor);
		} catch (SchoolCatalogNotFoundException exception) {
			throw new EnrollmentNotFoundException();
		} catch (SchoolCatalogAccessDeniedException exception) {
			throw new EnrollmentAccessDeniedException();
		}
	}

	private void validateYear(UUID establishmentId, UUID academicYearId, EmployeeActor actor) {
		if (!licenses.canAccessFeature(establishmentId, LicenseFeature.STUDENT_RECORDS, java.time.Instant.now())) {
			throw new EnrollmentAccessDeniedException();
		}
		try {
			calendar.findYear(establishmentId, academicYearId, actor);
		} catch (AcademicCalendarNotFoundException exception) {
			throw new EnrollmentNotFoundException();
		} catch (AcademicCalendarAccessDeniedException exception) {
			throw new EnrollmentAccessDeniedException();
		}
	}

	private static List<UUID> distinct(List<UUID> ids) {
		return List.copyOf(new LinkedHashSet<>(ids));
	}
}
