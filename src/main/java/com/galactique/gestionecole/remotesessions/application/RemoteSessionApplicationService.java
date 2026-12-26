package com.galactique.gestionecole.remotesessions.application;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.communication.application.AnnouncementApplicationService;
import com.galactique.gestionecole.enrollments.domain.Enrollment;
import com.galactique.gestionecole.enrollments.domain.EnrollmentRepository;
import com.galactique.gestionecole.guardians.application.GuardianApplicationService;
import com.galactique.gestionecole.guardians.application.GuardianNotFoundException;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.licenses.domain.LicenseFeature;
import com.galactique.gestionecole.remotesessions.domain.ChildRemoteSession;
import com.galactique.gestionecole.remotesessions.domain.ParticipationStatus;
import com.galactique.gestionecole.remotesessions.domain.RemoteSession;
import com.galactique.gestionecole.remotesessions.domain.RemoteSessionPage;
import com.galactique.gestionecole.remotesessions.domain.RemoteSessionPhase;
import com.galactique.gestionecole.remotesessions.domain.RemoteSessionRepository;
import com.galactique.gestionecole.remotesessions.domain.RemoteSessionStatus;
import com.galactique.gestionecole.remotesessions.domain.StudentParticipation;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYear;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYearRepository;
import com.galactique.gestionecole.security.application.CallerScopeService;
import com.galactique.gestionecole.students.domain.Student;
import com.galactique.gestionecole.tuition.domain.PaymentScheduleRepository;

/** Séances de cours à distance par lien externe ; le lien n'est rendu qu'au personnel habilité et aux tuteurs de la classe. */
@Service
public class RemoteSessionApplicationService {
	private static final int MAX_PAGE_SIZE = 100;
	private static final int MAX_TITLE = 160;
	private static final int MAX_INSTRUCTIONS = 2000;
	private static final int MAX_URL = 2000;
	private static final int MAX_ENTRIES = 500;
	private static final DateTimeFormatter SCHEDULE = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy 'à' HH:mm", Locale.FRENCH);

	private final RemoteSessionRepository sessions;
	private final AcademicYearRepository years;
	private final EnrollmentRepository enrollments;
	private final PaymentScheduleRepository schoolSettings;
	private final GuardianApplicationService guardians;
	private final AnnouncementApplicationService announcements;
	private final CallerScopeService callerScope;
	private final LicenseApplicationService licenses;
	private final Clock clock;

	public RemoteSessionApplicationService(RemoteSessionRepository sessions, AcademicYearRepository years,
		EnrollmentRepository enrollments, PaymentScheduleRepository schoolSettings, GuardianApplicationService guardians,
		AnnouncementApplicationService announcements, CallerScopeService callerScope, LicenseApplicationService licenses,
		Clock clock) {
		this.sessions = sessions;
		this.years = years;
		this.enrollments = enrollments;
		this.schoolSettings = schoolSettings;
		this.guardians = guardians;
		this.announcements = announcements;
		this.callerScope = callerScope;
		this.licenses = licenses;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public RemoteSessionPage<RemoteSession> findPage(UUID establishmentId, UUID academicYearId, UUID schoolClassId,
		LocalDate from, LocalDate to, int page, int size, String username) {
		requireStaffAccess(establishmentId, username);
		requireYear(establishmentId, academicYearId);
		requirePage(page, size);
		requirePeriod(from, to);
		if (schoolClassId != null && !sessions.classExists(establishmentId, schoolClassId)) {
			throw new RemoteSessionNotFoundException();
		}
		return sessions.findPage(establishmentId, academicYearId, schoolClassId, startOfDay(establishmentId, from),
			endOfDay(establishmentId, to), page, size);
	}

	@Transactional(readOnly = true)
	public RemoteSession get(UUID establishmentId, UUID academicYearId, UUID sessionId, String username) {
		requireStaffAccess(establishmentId, username);
		requireYear(establishmentId, academicYearId);
		return sessions.find(establishmentId, academicYearId, sessionId).orElseThrow(RemoteSessionNotFoundException::new);
	}

	@Transactional
	public RemoteSession create(UUID establishmentId, UUID academicYearId, RemoteSessionCommand command, String username) {
		requireStaffAccess(establishmentId, username);
		AcademicYear year = requireYear(establishmentId, academicYearId);
		if (command.schoolClassId() == null || command.subjectId() == null || command.teacherId() == null
			|| command.startsAt() == null || command.durationMinutes() == null) {
			throw new RemoteSessionValidationException(
				"schoolClassId, subjectId, teacherId, startsAt and durationMinutes are required");
		}
		if (!sessions.classExists(establishmentId, command.schoolClassId())) {
			throw new RemoteSessionNotFoundException();
		}
		Instant now = clock.instant();
		RemoteSession session = new RemoteSession(UUID.randomUUID(), establishmentId, academicYearId, command.schoolClassId(),
			null, command.subjectId(), null, command.teacherId(), null, title(command.title()),
			instructions(command.instructions()), command.startsAt(), duration(command.durationMinutes()),
			httpsUrl(command.meetingUrl(), "meetingUrl"), null, RemoteSessionStatus.SCHEDULED,
			!Boolean.FALSE.equals(command.notifyGuardians()), username, now, now);
		requireSchedulable(session, year);
		sessions.insert(session);
		RemoteSession created = reload(session);
		notifyGuardians(created, "Cours à distance", "Un cours à distance est prévu", username);
		return created;
	}

	@Transactional
	public RemoteSession update(UUID establishmentId, UUID academicYearId, UUID sessionId, RemoteSessionCommand command,
		String username) {
		requireStaffAccess(establishmentId, username);
		AcademicYear year = requireYear(establishmentId, academicYearId);
		RemoteSession current = lockScheduled(establishmentId, academicYearId, sessionId);
		RemoteSession updated = new RemoteSession(current.id(), establishmentId, academicYearId, current.schoolClassId(), null,
			command.subjectId() == null ? current.subjectId() : command.subjectId(), null,
			command.teacherId() == null ? current.teacherId() : command.teacherId(), null,
			command.title() == null ? current.title() : title(command.title()),
			command.instructions() == null ? current.instructions() : instructions(command.instructions()),
			command.startsAt() == null ? current.startsAt() : command.startsAt(),
			command.durationMinutes() == null ? current.durationMinutes() : duration(command.durationMinutes()),
			command.meetingUrl() == null ? current.meetingUrl() : httpsUrl(command.meetingUrl(), "meetingUrl"),
			command.replayUrl() == null ? current.replayUrl()
				: command.replayUrl().isBlank() ? null : httpsUrl(command.replayUrl(), "replayUrl"),
			current.status(), command.notifyGuardians() == null ? current.notifyGuardians() : command.notifyGuardians(),
			current.createdBy(), current.createdAt(), clock.instant());
		boolean rescheduled = !updated.startsAt().equals(current.startsAt())
			|| updated.durationMinutes() != current.durationMinutes();
		if (rescheduled || !updated.teacherId().equals(current.teacherId()) || !updated.subjectId().equals(current.subjectId())) {
			// Un replay reste ajoutable même si l'enseignant a quitté l'école depuis la séance.
			requireSchedulable(updated, year);
		}
		sessions.update(updated, username);
		RemoteSession saved = reload(updated);
		if (rescheduled || !saved.meetingUrl().equals(current.meetingUrl())) {
			notifyGuardians(saved, "Cours à distance modifié", "Un cours à distance a été modifié", username);
		}
		return saved;
	}

	@Transactional
	public RemoteSession cancel(UUID establishmentId, UUID academicYearId, UUID sessionId, String username) {
		requireStaffAccess(establishmentId, username);
		requireYear(establishmentId, academicYearId);
		RemoteSession s = lockScheduled(establishmentId, academicYearId, sessionId);
		sessions.update(new RemoteSession(s.id(), s.establishmentId(), s.academicYearId(), s.schoolClassId(), null, s.subjectId(),
			null, s.teacherId(), null, s.title(), s.instructions(), s.startsAt(), s.durationMinutes(), s.meetingUrl(),
			s.replayUrl(), RemoteSessionStatus.CANCELLED, s.notifyGuardians(), s.createdBy(), s.createdAt(), clock.instant()), username);
		RemoteSession cancelled = reload(s);
		notifyGuardians(cancelled, "Cours à distance annulé", "Un cours à distance est annulé", username);
		return cancelled;
	}

	@Transactional(readOnly = true)
	public List<StudentParticipation> findParticipation(UUID establishmentId, UUID academicYearId, UUID sessionId,
		String username) {
		return sessions.findParticipation(get(establishmentId, academicYearId, sessionId, username));
	}

	/** Saisie partielle possible : les élèves absents du corps gardent leur état. */
	@Transactional
	public List<StudentParticipation> recordParticipation(UUID establishmentId, UUID academicYearId, UUID sessionId,
		List<StudentParticipation> entries, String username) {
		requireStaffAccess(establishmentId, username);
		requireYear(establishmentId, academicYearId);
		Map<UUID, ParticipationStatus> byStudent = new HashMap<>();
		if (entries == null || entries.isEmpty() || entries.size() > MAX_ENTRIES || entries.stream().anyMatch(entry ->
			entry.studentId() == null || entry.status() == null || byStudent.put(entry.studentId(), entry.status()) != null)) {
			throw new RemoteSessionValidationException("entries must contain 1 to " + MAX_ENTRIES
				+ " distinct students, each with a status");
		}
		RemoteSession session = lockScheduled(establishmentId, academicYearId, sessionId);
		if (session.phaseAt(clock.instant()) == RemoteSessionPhase.UPCOMING) {
			throw new RemoteSessionConflictException("REMOTE_SESSION_NOT_STARTED", "The session has not started yet");
		}
		if (sessions.countEnrolled(session, byStudent.keySet()) != byStudent.size()) {
			throw new RemoteSessionValidationException("Every student must have an active enrollment in the session class");
		}
		sessions.saveParticipation(session, byStudent, username, clock.instant());
		return sessions.findParticipation(session);
	}

	/** Le lien n'est rendu que si l'enfant est lié au tuteur et a une inscription active dans la classe. */
	@Transactional(readOnly = true)
	public RemoteSessionPage<ChildRemoteSession> findForGuardian(UUID establishmentId, UUID studentId, UUID academicYearId,
		LocalDate from, LocalDate to, int page, int size, String username) {
		Student student;
		try {
			student = guardians.findLinkedChild(username, studentId);
		} catch (GuardianNotFoundException exception) {
			throw new RemoteSessionNotFoundException();
		}
		if (!student.establishmentId().equals(establishmentId)) {
			throw new RemoteSessionNotFoundException();
		}
		requireFeature(establishmentId, LicenseFeature.PARENT_PORTAL);
		requireFeature(establishmentId, LicenseFeature.LEARNING_CONTENT);
		requirePage(page, size);
		requirePeriod(from, to);
		// Comme les autres écrans du portail : une année archivée reste consultable.
		years.findByIdAndEstablishmentId(academicYearId, establishmentId).orElseThrow(RemoteSessionNotFoundException::new);
		Enrollment enrollment = enrollments.findByEstablishmentIdAndAcademicYearIdAndStudentId(establishmentId, academicYearId,
			studentId).filter(Enrollment::active).orElseThrow(RemoteSessionNotFoundException::new);
		return sessions.findPageForStudent(establishmentId, academicYearId, enrollment.schoolClassId(), studentId,
			startOfDay(establishmentId, from), endOfDay(establishmentId, to), page, size);
	}

	private void requireSchedulable(RemoteSession session, AcademicYear year) {
		LocalDate day = session.startsAt().atZone(zone(session.establishmentId())).toLocalDate();
		if (day.isBefore(year.startsOn()) || day.isAfter(year.endsOn())) {
			throw new RemoteSessionValidationException("startsAt must be within the academic year");
		}
		// Verrou pris avant les contrôles : deux planifications concurrentes ne peuvent pas se chevaucher.
		sessions.lockResources(session.schoolClassId(), session.teacherId());
		if (!sessions.subjectAssigned(session.establishmentId(), session.schoolClassId(), session.subjectId())) {
			throw new RemoteSessionValidationException("Subject must be assigned to the requested class");
		}
		if (!sessions.teacherActive(session.establishmentId(), session.teacherId())) {
			throw new RemoteSessionValidationException("Teacher must be an active employee of the establishment");
		}
		if (sessions.overlaps(session.establishmentId(), session.schoolClassId(), session.teacherId(), session.startsAt(),
			session.endsAt(), session.id())) {
			throw new RemoteSessionConflictException("REMOTE_SESSION_OVERLAP",
				"The teacher or the class already has a session at this time");
		}
	}

	/** Le lien et les instructions n'y figurent jamais : ils restent dans l'écran protégé des séances. */
	private void notifyGuardians(RemoteSession session, String heading, String sentence, String username) {
		if (!session.notifyGuardians()) {
			return;
		}
		String title = heading + " : " + session.subjectName();
		String body = sentence + " pour la classe " + session.schoolClassName() + ".\nMatière : " + session.subjectName()
			+ "\nDate : " + SCHEDULE.format(session.startsAt().atZone(zone(session.establishmentId())))
			+ "\nDurée : " + session.durationMinutes() + " minutes"
			+ (session.status() == RemoteSessionStatus.CANCELLED ? ""
				: "\nLe lien est disponible dans les cours à distance de votre enfant.");
		announcements.publishToClassGuardians(session.establishmentId(), session.academicYearId(), session.schoolClassId(),
			title.length() > MAX_TITLE ? title.substring(0, MAX_TITLE) : title, body, username);
	}

	private RemoteSession lockScheduled(UUID establishmentId, UUID academicYearId, UUID sessionId) {
		RemoteSession session = sessions.findForUpdate(establishmentId, academicYearId, sessionId)
			.orElseThrow(RemoteSessionNotFoundException::new);
		if (session.status() == RemoteSessionStatus.CANCELLED) {
			throw new RemoteSessionConflictException("REMOTE_SESSION_CANCELLED", "The session is cancelled");
		}
		return session;
	}

	private RemoteSession reload(RemoteSession session) {
		return sessions.find(session.establishmentId(), session.academicYearId(), session.id()).orElseThrow();
	}

	private void requireStaffAccess(UUID establishmentId, String username) {
		if (!callerScope.hasEstablishmentAccess(username, establishmentId)) {
			throw new AccessDeniedException("Establishment is outside caller scope");
		}
		requireFeature(establishmentId, LicenseFeature.LEARNING_CONTENT);
	}

	private void requireFeature(UUID establishmentId, LicenseFeature feature) {
		if (!licenses.canAccessFeature(establishmentId, feature, clock.instant())) {
			throw new AccessDeniedException(feature + " entitlement is required");
		}
	}

	private AcademicYear requireYear(UUID establishmentId, UUID academicYearId) {
		return years.findByIdAndEstablishmentId(academicYearId, establishmentId).filter(AcademicYear::enabled)
			.orElseThrow(RemoteSessionNotFoundException::new);
	}

	/** Fuseau déjà configuré par l'école pour ses échéances. */
	private ZoneId zone(UUID establishmentId) {
		return ZoneId.of(schoolSettings.reminderSettings(establishmentId).zoneId());
	}

	private Instant startOfDay(UUID establishmentId, LocalDate from) {
		return from == null ? null : from.atStartOfDay(zone(establishmentId)).toInstant();
	}

	/** {@code to} est inclus : la borne est le début du lendemain. */
	private Instant endOfDay(UUID establishmentId, LocalDate to) {
		return to == null ? null : to.plusDays(1).atStartOfDay(zone(establishmentId)).toInstant();
	}

	private static void requirePeriod(LocalDate from, LocalDate to) {
		if (from != null && to != null && to.isBefore(from)) {
			throw new RemoteSessionValidationException("to must not be before from");
		}
	}

	private static void requirePage(int page, int size) {
		if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
			throw new RemoteSessionValidationException("page must be non-negative and size must be between 1 and 100");
		}
	}

	private static String title(String value) {
		if (value == null || value.isBlank() || value.strip().length() > MAX_TITLE) {
			throw new RemoteSessionValidationException("title is required and must not exceed " + MAX_TITLE + " characters");
		}
		return value.strip();
	}

	private static String instructions(String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		if (value.strip().length() > MAX_INSTRUCTIONS) {
			throw new RemoteSessionValidationException("instructions must not exceed " + MAX_INSTRUCTIONS + " characters");
		}
		return value.strip();
	}

	private static int duration(int minutes) {
		if (minutes < 5 || minutes > 480) {
			throw new RemoteSessionValidationException("durationMinutes must be between 5 and 480");
		}
		return minutes;
	}

	private static String httpsUrl(String value, String field) {
		String url = value == null ? "" : value.strip();
		try {
			URI uri = new URI(url);
			if (url.length() <= MAX_URL && "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
				&& uri.getUserInfo() == null) {
				return url;
			}
		} catch (URISyntaxException exception) {
			// L'erreur commune ci-dessous ne répète pas le lien saisi.
		}
		throw new RemoteSessionValidationException(field + " must be a valid https URL of at most " + MAX_URL + " characters");
	}
}
