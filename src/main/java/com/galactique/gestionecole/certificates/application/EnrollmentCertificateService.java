package com.galactique.gestionecole.certificates.application;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;
import org.springframework.stereotype.Service;

import com.galactique.gestionecole.documents.application.DocumentBrandingService;
import com.galactique.gestionecole.documents.application.DocumentType;
import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.employees.domain.Employee;
import com.galactique.gestionecole.employees.domain.EmployeeRepository;
import com.galactique.gestionecole.enrollments.application.EnrollmentAccessDeniedException;
import com.galactique.gestionecole.enrollments.application.EnrollmentApplicationService;
import com.galactique.gestionecole.enrollments.application.EnrollmentNotFoundException;
import com.galactique.gestionecole.enrollments.domain.Enrollment;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.guardians.application.GuardianApplicationService;
import com.galactique.gestionecole.guardians.application.GuardianChildPortalApplicationService;
import com.galactique.gestionecole.guardians.application.GuardianNotFoundException;
import com.galactique.gestionecole.guardians.domain.Guardian;
import com.galactique.gestionecole.certificates.application.CertificateDelivery.Status;
import com.galactique.gestionecole.certificates.application.EnrollmentCertificateConflictException.Reason;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.licenses.domain.LicenseFeature;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYearRepository;
import com.galactique.gestionecole.schoolclasses.domain.Classroom;
import com.galactique.gestionecole.schoolclasses.domain.ClassroomRepository;
import com.galactique.gestionecole.schoolclasses.domain.SchoolClass;
import com.galactique.gestionecole.schoolclasses.domain.SchoolClassRepository;
import com.galactique.gestionecole.students.application.StudentApplicationService;
import com.galactique.gestionecole.students.domain.Student;
import com.galactique.gestionecole.tuition.application.CertificateFeeRequirementService;
import com.galactique.gestionecole.tuition.domain.PaymentScheduleRepository;

/** Volontairement sans transaction : le rendu et les envois SMTP ne doivent pas retenir de connexion à la base. */
@Service
public class EnrollmentCertificateService {
	private static final Logger logger = LoggerFactory.getLogger(EnrollmentCertificateService.class);

	private final EnrollmentApplicationService enrollments;
	private final StudentApplicationService students;
	private final GuardianApplicationService guardians;
	private final EstablishmentRepository establishments;
	private final AcademicYearRepository years;
	private final SchoolClassRepository schoolClasses;
	private final ClassroomRepository classrooms;
	private final PaymentScheduleRepository settings;
	private final CertificateFeeRequirementService requiredFees;
	private final EmployeeRepository employees;
	private final EnrollmentCertificatePdfRenderer renderer;
	private final EnrollmentCertificateMailer mailer;
	private final GuardianChildPortalApplicationService childPortal;
	private final LicenseApplicationService licenses;
	private final DocumentBrandingService branding;
	private final Clock clock;

	public EnrollmentCertificateService(EnrollmentApplicationService enrollments, StudentApplicationService students,
		GuardianApplicationService guardians, EstablishmentRepository establishments, AcademicYearRepository years,
		SchoolClassRepository schoolClasses, ClassroomRepository classrooms, PaymentScheduleRepository settings,
		CertificateFeeRequirementService requiredFees, EmployeeRepository employees,
		EnrollmentCertificatePdfRenderer renderer, EnrollmentCertificateMailer mailer,
		GuardianChildPortalApplicationService childPortal, LicenseApplicationService licenses,
		DocumentBrandingService branding, Clock clock) {
		this.enrollments = enrollments;
		this.students = students;
		this.guardians = guardians;
		this.establishments = establishments;
		this.years = years;
		this.schoolClasses = schoolClasses;
		this.classrooms = classrooms;
		this.settings = settings;
		this.requiredFees = requiredFees;
		this.employees = employees;
		this.renderer = renderer;
		this.mailer = mailer;
		this.childPortal = childPortal;
		this.licenses = licenses;
		this.branding = branding;
		this.clock = clock;
	}

	/** Même règle que la délivrance, pour l’annoncer avant de la demander. */
	public CertificateAvailability availability(UUID establishmentId, UUID academicYearId, UUID studentId,
		EmployeeActor actor) {
		Enrollment enrollment = enrollments.findEnrollmentForAttendanceHistory(establishmentId, academicYearId,
			studentId, actor);
		return availability(enrollment);
	}

	/** Le lien du tuteur avec l’élève et les accès au portail sont contrôlés avant toute lecture. */
	public CertificateAvailability availabilityForGuardian(String username, UUID establishmentId, UUID academicYearId,
		UUID studentId) {
		return availability(guardianEnrollment(username, establishmentId, academicYearId, studentId));
	}

	/** Le parent reçoit la version portant les initiales de l’école, comme par e-mail. */
	public EnrollmentCertificatePdf generateForGuardian(String username, UUID establishmentId, UUID academicYearId,
		UUID studentId) {
		Enrollment enrollment = guardianEnrollment(username, establishmentId, academicYearId, studentId);
		requireDeliverable(enrollment);
		return generate(enrollment, students.findForGuardian(establishmentId, studentId), true);
	}

	private Enrollment guardianEnrollment(String username, UUID establishmentId, UUID academicYearId, UUID studentId) {
		Enrollment enrollment = childPortal.requireEnrollment(username, establishmentId, studentId, academicYearId);
		if (!licenses.canAccessFeature(establishmentId, LicenseFeature.STUDENT_RECORDS, clock.instant())) {
			throw new EnrollmentAccessDeniedException();
		}
		return enrollment;
	}

	private CertificateAvailability availability(Enrollment enrollment) {
		if (!enrollment.active()) {
			return new CertificateAvailability(Reason.ENROLLMENT_NOT_ACTIVE, List.of());
		}
		List<String> unpaid = unpaidFeeTypes(enrollment);
		return new CertificateAvailability(unpaid.isEmpty() ? null : Reason.REQUIRED_FEES_UNPAID, unpaid);
	}

	public EnrollmentCertificatePdf generate(UUID establishmentId, UUID academicYearId, UUID studentId,
		EmployeeActor actor) {
		return generate(establishmentId, academicYearId, studentId, false, actor);
	}

	private EnrollmentCertificatePdf generate(UUID establishmentId, UUID academicYearId, UUID studentId,
		boolean issueMentionShown, EmployeeActor actor) {
		// Contrôle le périmètre et les licences, et accepte un élève archivé : un ancien élève peut demander
		// le certificat d’une année passée, tant que cette année n’est pas désactivée.
		Enrollment enrollment = enrollments.findEnrollmentForAttendanceHistory(establishmentId, academicYearId,
			studentId, actor);
		requireDeliverable(enrollment);
		return generate(enrollment, students.findIncludingArchived(establishmentId, studentId, actor), issueMentionShown);
	}

	private void requireDeliverable(Enrollment enrollment) {
		if (!enrollment.active()) {
			throw new EnrollmentCertificateConflictException(Reason.ENROLLMENT_NOT_ACTIVE);
		}
		List<String> unpaid = unpaidFeeTypes(enrollment);
		if (!unpaid.isEmpty()) {
			throw EnrollmentCertificateConflictException.requiredFeesUnpaid(unpaid);
		}
	}

	private EnrollmentCertificatePdf generate(Enrollment enrollment, Student student, boolean issueMentionShown) {
		UUID establishmentId = enrollment.establishmentId();
		UUID academicYearId = enrollment.academicYearId();
		var establishment = establishments.findById(establishmentId).orElseThrow(EnrollmentNotFoundException::new);
		var year = years.findByIdAndEstablishmentId(academicYearId, establishmentId)
			.orElseThrow(EnrollmentNotFoundException::new);
		var schoolClass = schoolClasses.findIncludingArchivedByIdAndEstablishmentId(enrollment.schoolClassId(),
			establishmentId).orElseThrow(EnrollmentNotFoundException::new);
		String classroom = enrollment.classroomId() == null ? null : classrooms.findInYear(establishmentId, academicYearId, enrollment.classroomId())
			.map(Classroom::name).orElse(null);
		ZoneId zone = ZoneId.of(settings.reminderSettings(establishmentId).zoneId());
		var document = new EnrollmentCertificateDocument(establishment.name(), establishment.code(),
			establishment.city(), year.name(),
			year.startsOn(), year.endsOn(), student.firstName(), student.lastName(), student.studentNumber(),
			student.dateOfBirth(), student.civilStatus(), className(schoolClass), enrollment.repeating(), classroom, LocalDate.now(clock.withZone(zone)),
			issueMentionShown, issueMentionShown ? administratorInitials(establishmentId) : null,
			branding.branding(establishmentId, DocumentType.ENROLLMENT_CERTIFICATE, enrollment.id()));
		String fileName = "certificat-scolarite-" + slug(student.studentNumber()) + "-" + slug(year.name()) + ".pdf";
		return new EnrollmentCertificatePdf(fileName, renderer.render(document), document);
	}

	/**
	 * Envoie le certificat aux seuls tuteurs liés à l’élève, jamais à une adresse libre.
	 *
	 * @param guardianIds tuteurs choisis ; liste vide pour tous les tuteurs de l’élève
	 */
	public List<CertificateDelivery> send(UUID establishmentId, UUID academicYearId, UUID studentId,
		List<UUID> guardianIds, EmployeeActor actor) {
		List<Guardian> recipients = recipients(guardians.findByStudent(establishmentId, studentId, actor), guardianIds);
		if (recipients.stream().allMatch(guardian -> guardian.email() == null)) {
			throw new EnrollmentCertificateConflictException(Reason.GUARDIAN_EMAIL_MISSING);
		}
		EnrollmentCertificatePdf certificate = generate(establishmentId, academicYearId, studentId, true, actor);
		List<CertificateDelivery> deliveries = new ArrayList<>();
		for (Guardian guardian : recipients) {
			deliveries.add(new CertificateDelivery(guardian.id(), send(guardian, certificate, studentId)));
		}
		if (deliveries.stream().noneMatch(delivery -> delivery.status() == Status.SENT)) {
			throw new EnrollmentCertificateNotSentException();
		}
		return deliveries;
	}

	private List<String> unpaidFeeTypes(Enrollment enrollment) {
		return requiredFees.unpaidFeeTypes(enrollment.establishmentId(), enrollment.academicYearId(),
			enrollment.studentId(), enrollment.schoolClassId());
	}

	/** Le plus ancien administrateur actif signe pour l’école ; null si elle n’en a pas. */
	private String administratorInitials(UUID establishmentId) {
		return employees.findAllByEstablishmentId(establishmentId).stream()
			.filter(employee -> employee.enabled() && employee.establishmentAdmin())
			.min(Comparator.comparing(Employee::createdAt).thenComparing(Employee::id))
			.map(employee -> initials(employee.firstName() + " " + employee.lastName())).orElse(null);
	}

	/** « Jean-Marc Ngo » donne « J.M.N. ». */
	static String initials(String fullName) {
		return Arrays.stream(fullName.split("[^\\p{L}]+")).filter(part -> !part.isEmpty())
			.map(part -> part.substring(0, part.offsetByCodePoints(0, 1)).toUpperCase(Locale.FRANCE) + ".")
			.collect(Collectors.joining());
	}

	private Status send(Guardian guardian, EnrollmentCertificatePdf certificate, UUID studentId) {
		if (guardian.email() == null) {
			return Status.NO_EMAIL;
		}
		try {
			mailer.send(guardian, certificate);
			logger.info("Certificat de scolarité envoyé studentId={} guardianId={}", studentId, guardian.id());
			return Status.SENT;
		} catch (MailException exception) {
			// Le message SMTP peut citer l’adresse du tuteur : seul le type d’erreur est journalisé.
			logger.warn("Certificat de scolarité non envoyé studentId={} guardianId={} cause={}", studentId,
				guardian.id(), exception.getClass().getName());
			return Status.FAILED;
		}
	}

	private static List<Guardian> recipients(List<Guardian> linked, List<UUID> guardianIds) {
		if (guardianIds.isEmpty()) {
			return linked;
		}
		var selected = new LinkedHashSet<>(guardianIds);
		List<Guardian> recipients = linked.stream().filter(guardian -> selected.contains(guardian.id())).toList();
		if (recipients.size() != selected.size()) {
			throw new GuardianNotFoundException();
		}
		return recipients;
	}

	private static String className(SchoolClass schoolClass) {
		return schoolClass.series() == null ? schoolClass.name() : schoolClass.name() + " " + schoolClass.series();
	}

	private static String slug(String value) {
		return value.replaceAll("[^A-Za-z0-9._-]", "_");
	}
}
