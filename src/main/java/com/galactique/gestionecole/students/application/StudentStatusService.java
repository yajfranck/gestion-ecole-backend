package com.galactique.gestionecole.students.application;

import java.time.Clock;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.students.domain.Student;
import com.galactique.gestionecole.students.domain.StudentRepository;
import com.galactique.gestionecole.students.domain.StudentStatus;
import com.galactique.gestionecole.students.domain.StudentStatusChange;
import com.galactique.gestionecole.students.domain.StudentStatusHistoryRepository;

/**
 * Règle unique des statuts de dossier. Toute inscription et toute annulation passent par ce service ; l'accès à
 * l'établissement est contrôlé par l'appelant. La fiche est verrouillée avant chaque décision.
 */
@Service
public class StudentStatusService {
	private static final Set<StudentStatus> DEPARTED = EnumSet.of(StudentStatus.TRANSFERRED, StudentStatus.LEFT);
	private static final Set<StudentStatus> CLOSED =
		EnumSet.of(StudentStatus.TRANSFERRED, StudentStatus.LEFT, StudentStatus.ARCHIVED);

	private final StudentRepository students;
	private final StudentStatusHistoryRepository history;
	private final Clock clock;

	public StudentStatusService(StudentRepository students, StudentStatusHistoryRepository history, Clock clock) {
		this.students = students;
		this.history = history;
		this.clock = clock;
	}

	@Transactional
	public void recordCreation(Student student, String username) {
		record(student, null, student.status(), null, null, null, username);
	}

	/**
	 * À appeler dans la transaction d'inscription, après le verrou de l'année et avant celui de la classe,
	 * dans le même ordre que l'annulation.
	 */
	@Transactional
	public void activateForEnrollment(UUID establishmentId, UUID studentId, String username) {
		Student student = lock(establishmentId, studentId);
		if (!student.enabled()) {
			throw new StudentNotFoundException();
		}
		if (DEPARTED.contains(student.status())) {
			throw new StudentReintegrationRequiredException();
		}
		if (student.status() == StudentStatus.PRE_REGISTERED) {
			apply(student, StudentStatus.ACTIVE, null, null, null, username);
		}
	}

	/** Le dossier ne redevient préinscrit que s'il ne reste aucune inscription active. */
	@Transactional
	public void enrollmentCancelled(UUID establishmentId, UUID studentId, String username) {
		Student student = lock(establishmentId, studentId);
		if (student.status() == StudentStatus.ACTIVE && !students.hasActiveEnrollment(studentId, establishmentId)) {
			apply(student, StudentStatus.PRE_REGISTERED, null, null, null, username);
		}
	}

	@Transactional
	Student change(UUID establishmentId, UUID studentId, ChangeStudentStatusCommand command, String username) {
		StudentStatus target = command.status();
		String reason = text(command.reason());
		String destination = text(command.destinationSchool());
		if (DEPARTED.contains(target) && reason == null) {
			throw new InvalidStudentStatusChangeException("reason is required for TRANSFERRED and LEFT");
		}
		if (destination != null && target != StudentStatus.TRANSFERRED) {
			throw new InvalidStudentStatusChangeException("destinationSchool is only allowed for TRANSFERRED");
		}
		Student student = lock(establishmentId, studentId);
		if (target == StudentStatus.ACTIVE) {
			throw new StudentConflictException("STUDENT_ACTIVATION_BY_ENROLLMENT_ONLY", "Only an enrollment can activate a student record");
		}
		if (student.status() == target) {
			throw new StudentConflictException("STUDENT_STATUS_UNCHANGED", "The student record already has this status");
		}
		if (target == StudentStatus.PRE_REGISTERED && !CLOSED.contains(student.status())) {
			throw new StudentConflictException("STUDENT_ACTIVE_ENROLLMENT", "Cancel the active enrollment to return the record to pre-registration");
		}
		if (student.status() == StudentStatus.ARCHIVED && target != StudentStatus.PRE_REGISTERED) {
			throw new StudentConflictException("STUDENT_REINTEGRATION_REQUIRED", "Reintegrate the archived record before changing its status");
		}
		if (CLOSED.contains(target)) {
			requireNoOpenEnrollment(establishmentId, studentId);
		}
		return apply(student, target, reason, command.effectiveDate(), destination, username);
	}

	@Transactional
	void archive(UUID establishmentId, UUID studentId, String username) {
		Student student = lock(establishmentId, studentId);
		if (!student.enabled()) {
			throw new StudentNotFoundException();
		}
		requireNoOpenEnrollment(establishmentId, studentId);
		apply(student, StudentStatus.ARCHIVED, null, null, null, username);
	}

	@Transactional(readOnly = true)
	List<StudentStatusChange> findHistory(UUID establishmentId, UUID studentId) {
		return history.findAll(establishmentId, studentId);
	}

	/** L'inscription active occupe une place et porte des créances : elle doit être annulée d'abord. */
	private void requireNoOpenEnrollment(UUID establishmentId, UUID studentId) {
		if (students.isEnrolledInOpenYear(studentId, establishmentId, LocalDate.now(clock))) {
			throw new StudentConflictException("STUDENT_ACTIVE_ENROLLMENT", "The student still has an active enrollment in an open academic year");
		}
	}

	private Student lock(UUID establishmentId, UUID studentId) {
		return students.findForUpdate(studentId, establishmentId).orElseThrow(StudentNotFoundException::new);
	}

	private Student apply(Student student, StudentStatus target, String reason, LocalDate effectiveDate,
		String destinationSchool, String username) {
		Student updated = students.updateStatus(student.id(), student.establishmentId(), target);
		record(student, student.status(), target, reason, effectiveDate, destinationSchool, username);
		return updated;
	}

	private void record(Student student, StudentStatus from, StudentStatus to, String reason, LocalDate effectiveDate,
		String destinationSchool, String username) {
		history.add(new StudentStatusChange(UUID.randomUUID(), student.establishmentId(), student.id(), from, to, reason,
			effectiveDate == null ? LocalDate.now(clock) : effectiveDate, destinationSchool, username, clock.instant()));
	}

	private static String text(String value) {
		return value == null || value.isBlank() ? null : value.strip();
	}
}
