package com.galactique.gestionecole.studentimports.application;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.enrollments.application.EnrollmentApplicationService;
import com.galactique.gestionecole.enrollments.application.EnrollmentPaymentConflictException;
import com.galactique.gestionecole.enrollments.application.EnrollmentPaymentValidationException;
import com.galactique.gestionecole.enrollments.domain.EnrollmentRepository;
import com.galactique.gestionecole.guardians.application.GuardianApplicationService;
import com.galactique.gestionecole.guardians.application.GuardianConflictException;
import com.galactique.gestionecole.guardians.application.GuardianNotFoundException;
import com.galactique.gestionecole.guardians.application.PendingGuardianInvitation;
import com.galactique.gestionecole.guardians.domain.GuardianRelationship;
import com.galactique.gestionecole.schoolclasses.application.SchoolCalendarApplicationService;
import com.galactique.gestionecole.schoolclasses.application.SchoolCatalogApplicationService;
import com.galactique.gestionecole.schoolclasses.domain.Classroom;
import com.galactique.gestionecole.studentimports.application.ClassroomResolver.ClassWithRooms;
import com.galactique.gestionecole.studentimports.domain.StudentImport;
import com.galactique.gestionecole.studentimports.domain.StudentImportError;
import com.galactique.gestionecole.studentimports.domain.StudentImportError.Code;
import com.galactique.gestionecole.studentimports.domain.StudentImportRepository;
import com.galactique.gestionecole.students.application.CreateStudentCommand;
import com.galactique.gestionecole.students.application.StudentApplicationService;
import com.galactique.gestionecole.students.application.StudentConflictException;
import com.galactique.gestionecole.students.domain.StudentCivilStatus;
import com.galactique.gestionecole.students.domain.StudentGender;
import com.galactique.gestionecole.subscriptions.application.SubscriptionQuotaService;

import jakarta.validation.Validator;
import jakarta.validation.constraints.Email;

/** Contrôle toutes les lignes puis les enregistre dans une seule transaction : tout le fichier ou rien. */
@Component
class StudentImportWriter {
	private static final int FLUSH_INTERVAL = 20;
	private static final List<DateTimeFormatter> DATE_FORMATS = List.of(
		DateTimeFormatter.ofPattern("uuuu-M-d").withResolverStyle(ResolverStyle.STRICT),
		DateTimeFormatter.ofPattern("d/M/uuuu").withResolverStyle(ResolverStyle.STRICT));
	private static final Map<String, GuardianRelationship> RELATIONSHIPS = Map.ofEntries(
		Map.entry("pere", GuardianRelationship.FATHER), Map.entry("mere", GuardianRelationship.MOTHER),
		Map.entry("oncle", GuardianRelationship.UNCLE), Map.entry("tante", GuardianRelationship.AUNT),
		Map.entry("frere", GuardianRelationship.SIBLING), Map.entry("soeur", GuardianRelationship.SIBLING),
		Map.entry("frere/soeur", GuardianRelationship.SIBLING), Map.entry("autre", GuardianRelationship.OTHER));

	private static final Map<String, StudentGender> GENDERS = Map.of(
		"m", StudentGender.MALE, "masculin", StudentGender.MALE, "male", StudentGender.MALE,
		"f", StudentGender.FEMALE, "feminin", StudentGender.FEMALE, "female", StudentGender.FEMALE);

	private record EmailValue(@Email String value) {
	}

	/** {@code classroomId} est null si l’élève reste à affecter à une salle. */
	private record Placement(UUID schoolClassId, UUID classroomId) {
	}

	private record PreparedRow(int line, CreateStudentCommand student, Placement placement, String guardianFirstName,
		String guardianLastName, String guardianEmail, GuardianRelationship relationship) {
	}

	private final StudentApplicationService students;
	private final GuardianApplicationService guardians;
	private final EnrollmentApplicationService enrollments;
	private final EnrollmentRepository enrollmentRepository;
	private final SchoolCalendarApplicationService calendar;
	private final SchoolCatalogApplicationService catalog;
	private final StudentImportRepository imports;
	private final SubscriptionQuotaService subscriptionQuotas;
	private final StudentImportPersistenceContext persistenceContext;
	private final Validator validator;
	private final Clock clock;

	StudentImportWriter(StudentApplicationService students, GuardianApplicationService guardians,
		EnrollmentApplicationService enrollments, EnrollmentRepository enrollmentRepository,
		SchoolCalendarApplicationService calendar, SchoolCatalogApplicationService catalog,
		StudentImportRepository imports, StudentImportPersistenceContext persistenceContext, Validator validator,
		SubscriptionQuotaService subscriptionQuotas, Clock clock) {
		this.subscriptionQuotas = subscriptionQuotas;
		this.students = students;
		this.guardians = guardians;
		this.enrollments = enrollments;
		this.enrollmentRepository = enrollmentRepository;
		this.calendar = calendar;
		this.catalog = catalog;
		this.imports = imports;
		this.persistenceContext = persistenceContext;
		this.validator = validator;
		this.clock = clock;
	}

	/** Le passage à l’état terminé est validé avec les élèves ; les invitations restent à envoyer par l’appelant. */
	@Transactional
	public Collection<PendingGuardianInvitation> write(StudentImport studentImport, List<StudentImportRow> rows,
		String deferralApprovalReason, EmployeeActor actor) {
		UUID establishmentId = studentImport.establishmentId();
		UUID academicYearId = studentImport.academicYearId();
		// Sérialise les imports et inscriptions d’une même année : les doublons et capacités contrôlés restent vrais.
		calendar.lockYearForEnrollment(establishmentId, academicYearId, actor);
		List<PreparedRow> prepared = prepare(establishmentId, academicYearId, rows, actor);
		// Chaque ligne crée un élève : tout le fichier doit tenir dans le quota avant la première écriture.
		subscriptionQuotas.requireEnrollmentCapacity(establishmentId, academicYearId, prepared.size());
		Map<UUID, PendingGuardianInvitation> invitations = new LinkedHashMap<>();
		// Les élèves existants, chargés pour repérer les doublons, n’ont plus à être suivis.
		persistenceContext.flushAndClear();
		int saved = 0;
		for (PreparedRow row : prepared) {
			save(establishmentId, academicYearId, row, invitations, deferralApprovalReason, actor);
			// Hibernate recontrôle toutes les entités suivies avant chaque requête : leur nombre doit rester borné.
			if (++saved % FLUSH_INTERVAL == 0) {
				persistenceContext.flushAndClear();
			}
		}
		int withoutClassroom = (int) prepared.stream().filter(row -> row.placement().classroomId() == null).count();
		imports.markCompleted(studentImport.id(), prepared.size(), withoutClassroom, invitations.size(), clock.instant());
		return invitations.values();
	}

	private void save(UUID establishmentId, UUID academicYearId, PreparedRow row,
		Map<UUID, PendingGuardianInvitation> invitations, String deferralApprovalReason, EmployeeActor actor) {
		UUID studentId;
		try {
			studentId = students.create(establishmentId, row.student(), actor).id();
		} catch (StudentConflictException exception) {
			throw invalid(row.line(), StudentImportColumn.NATIONAL_STUDENT_NUMBER, Code.STUDENT_ALREADY_EXISTS,
				"Une fiche de l’établissement, peut-être archivée, porte déjà ce matricule national");
		}
		try {
			enrollments.createImported(establishmentId, academicYearId, studentId, row.placement().schoolClassId(),
				row.placement().classroomId(), deferralApprovalReason, actor);
		} catch (EnrollmentPaymentValidationException | EnrollmentPaymentConflictException exception) {
			throw invalid(row.line(), StudentImportColumn.SCHOOL_CLASS, Code.PAYMENT_PLAN_CONFLICT,
				"Les modalités de paiement des frais de cette classe exigent un choix ou un accord individuel : "
					+ "définissez une modalité par défaut ou inscrivez l’élève manuellement");
		}
		try {
			var link = guardians.linkImported(establishmentId, studentId, row.guardianFirstName(), row.guardianLastName(),
				row.guardianEmail(), row.relationship(), actor);
			if (GuardianApplicationService.INVITATION_PENDING.equals(link.status())) {
				// Une seule invitation par tuteur, même s’il a plusieurs enfants dans le fichier.
				invitations.computeIfAbsent(link.guardian().id(), id -> guardians.createInvitation(link.guardian(), establishmentId));
			}
		} catch (GuardianConflictException | GuardianNotFoundException exception) {
			throw invalid(row.line(), StudentImportColumn.GUARDIAN_EMAIL, Code.GUARDIAN_CONFLICT,
				"Cette adresse correspond à un tuteur désactivé ou rattaché à un autre compte");
		}
	}

	private List<PreparedRow> prepare(UUID establishmentId, UUID academicYearId, List<StudentImportRow> rows,
		EmployeeActor actor) {
		var resolver = new ClassroomResolver(catalog.findClasses(establishmentId, actor).stream()
			.map(item -> new ClassWithRooms(item, catalog.findClassrooms(establishmentId, academicYearId, item.id(), actor)))
			.toList());
		Set<String> existingStudents = new HashSet<>();
		Set<String> existingNumbers = new HashSet<>();
		Map<String, Integer> studentLines = new HashMap<>();
		Map<String, Integer> numberLines = new HashMap<>();
		students.findAll(establishmentId, actor).forEach(student -> {
			existingStudents.add(studentKey(student.lastName(), student.firstName(), student.dateOfBirth()));
			if (student.civilStatus().nationalStudentNumber() != null) {
				existingNumbers.add(student.civilStatus().nationalStudentNumber());
			}
		});
		Map<String, String> guardianNames = new HashMap<>();
		Map<UUID, Long> occupancy = new HashMap<>();
		List<StudentImportError> errors = new ArrayList<>();
		List<PreparedRow> prepared = new ArrayList<>();
		for (StudentImportRow row : rows) {
			int errorsBefore = errors.size();
			checkCells(row, errors);
			LocalDate dateOfBirth = dateOfBirth(row, errors);
			StudentGender gender = gender(row, errors);
			String nationalNumber = nationalNumber(row, existingNumbers, numberLines, errors);
			GuardianRelationship relationship = relationship(row, errors);
			String email = email(row, guardianNames, errors);
			Placement placement = placement(row, resolver, occupancy, errors);
			// Doublon recherché seulement si l’identité de l’élève est elle-même valide.
			if (errors.size() == errorsBefore) {
				checkDuplicate(row, dateOfBirth, existingStudents, studentLines, errors);
			}
			if (errors.isEmpty()) {
				prepared.add(new PreparedRow(row.line(), new CreateStudentCommand(
					row.get(StudentImportColumn.STUDENT_FIRST_NAME), row.get(StudentImportColumn.STUDENT_LAST_NAME), dateOfBirth,
					null, new StudentCivilStatus(gender, row.get(StudentImportColumn.PLACE_OF_BIRTH), nationalNumber)),
					placement, row.get(StudentImportColumn.GUARDIAN_FIRST_NAME),
					row.get(StudentImportColumn.GUARDIAN_LAST_NAME), email, relationship));
			}
		}
		if (!errors.isEmpty()) {
			throw new InvalidStudentImportRowsException(errors);
		}
		return prepared;
	}

	private static void checkCells(StudentImportRow row, List<StudentImportError> errors) {
		if (row.tooManyColumns()) {
			errors.add(new StudentImportError(row.line(), null, Code.TOO_MANY_COLUMNS,
				"La ligne contient plus de valeurs que l’en-tête ; citez entre guillemets les valeurs contenant le séparateur"));
		}
		for (StudentImportColumn column : StudentImportColumn.values()) {
			String value = row.get(column);
			if (value == null && column.required()) {
				errors.add(error(row, column, Code.REQUIRED, "Valeur obligatoire"));
			} else if (value != null && value.length() > column.maxLength()) {
				errors.add(error(row, column, Code.INVALID_VALUE, column.maxLength() + " caractères maximum"));
			}
		}
	}

	private LocalDate dateOfBirth(StudentImportRow row, List<StudentImportError> errors) {
		String value = usable(row, StudentImportColumn.DATE_OF_BIRTH);
		if (value == null) {
			return null;
		}
		for (DateTimeFormatter format : DATE_FORMATS) {
			try {
				LocalDate date = LocalDate.parse(value, format);
				if (!date.isAfter(LocalDate.now(clock))) {
					return date;
				}
				errors.add(error(row, StudentImportColumn.DATE_OF_BIRTH, Code.INVALID_VALUE, "La date est dans le futur"));
				return null;
			} catch (DateTimeParseException ignored) {
				// Le format suivant est essayé ; l’erreur est ajoutée si aucun ne convient.
			}
		}
		errors.add(error(row, StudentImportColumn.DATE_OF_BIRTH, Code.INVALID_VALUE,
			"Date invalide ; formats acceptés : JJ/MM/AAAA ou AAAA-MM-JJ"));
		return null;
	}

	private static StudentGender gender(StudentImportRow row, List<StudentImportError> errors) {
		String value = usable(row, StudentImportColumn.GENDER);
		if (value == null) {
			return null;
		}
		StudentGender gender = GENDERS.get(ImportText.normalize(value));
		if (gender == null) {
			errors.add(error(row, StudentImportColumn.GENDER, Code.INVALID_VALUE,
				"Sexe inconnu ; valeurs acceptées : M, F, masculin, féminin"));
		}
		return gender;
	}

	/** Une fiche archivée peut encore porter le matricule : la création le refuse alors, et tout le fichier est annulé. */
	private static String nationalNumber(StudentImportRow row, Set<String> existingNumbers,
		Map<String, Integer> numberLines, List<StudentImportError> errors) {
		String number = StudentCivilStatus.normalizeNationalNumber(
			usable(row, StudentImportColumn.NATIONAL_STUDENT_NUMBER));
		if (number == null) {
			return null;
		}
		if (!StudentCivilStatus.isValidNationalNumber(number)) {
			errors.add(error(row, StudentImportColumn.NATIONAL_STUDENT_NUMBER, Code.INVALID_VALUE,
				"Matricule invalide ; lettres, chiffres, tirets et barres obliques, 30 caractères maximum"));
			return null;
		}
		Integer firstLine = numberLines.putIfAbsent(number, row.line());
		if (firstLine != null) {
			errors.add(error(row, StudentImportColumn.NATIONAL_STUDENT_NUMBER, Code.DUPLICATE_IN_FILE,
				"Matricule national déjà présent ligne " + firstLine));
		} else if (existingNumbers.contains(number)) {
			errors.add(error(row, StudentImportColumn.NATIONAL_STUDENT_NUMBER, Code.STUDENT_ALREADY_EXISTS,
				"Un élève de l’établissement porte déjà ce matricule national"));
		}
		return number;
	}

	private static GuardianRelationship relationship(StudentImportRow row, List<StudentImportError> errors) {
		String value = usable(row, StudentImportColumn.GUARDIAN_RELATIONSHIP);
		if (value == null) {
			return null;
		}
		GuardianRelationship relationship = RELATIONSHIPS.get(ImportText.normalize(value));
		if (relationship == null) {
			errors.add(error(row, StudentImportColumn.GUARDIAN_RELATIONSHIP, Code.INVALID_VALUE,
				"Type inconnu ; valeurs acceptées : père, mère, oncle, tante, frère, sœur, autre"));
		}
		return relationship;
	}

	private String email(StudentImportRow row, Map<String, String> guardianNames, List<StudentImportError> errors) {
		String value = usable(row, StudentImportColumn.GUARDIAN_EMAIL);
		if (value == null) {
			return null;
		}
		String email = value.toLowerCase(Locale.ROOT);
		if (!validator.validate(new EmailValue(email)).isEmpty()) {
			errors.add(error(row, StudentImportColumn.GUARDIAN_EMAIL, Code.INVALID_VALUE, "Adresse e-mail invalide"));
			return null;
		}
		String lastName = row.get(StudentImportColumn.GUARDIAN_LAST_NAME);
		String firstName = row.get(StudentImportColumn.GUARDIAN_FIRST_NAME);
		if (lastName != null && firstName != null) {
			String name = ImportText.normalize(lastName) + "|" + ImportText.normalize(firstName);
			String known = guardianNames.putIfAbsent(email, name);
			// Une adresse recopiée par erreur donnerait à un tuteur l’accès au dossier d’un autre enfant.
			if (known != null && !known.equals(name)) {
				errors.add(error(row, StudentImportColumn.GUARDIAN_EMAIL, Code.GUARDIAN_CONFLICT,
					"Cette adresse est déjà utilisée dans le fichier pour un tuteur portant un autre nom"));
			}
		}
		return email;
	}

	private Placement placement(StudentImportRow row, ClassroomResolver resolver, Map<UUID, Long> occupancy,
		List<StudentImportError> errors) {
		String value = usable(row, StudentImportColumn.SCHOOL_CLASS);
		if (value == null) {
			return null;
		}
		var resolution = resolver.resolve(value);
		if (resolution.error() != null) {
			errors.add(error(row, StudentImportColumn.SCHOOL_CLASS, resolution.error(),
				resolution.error() == Code.AMBIGUOUS_CLASS
					? "Plusieurs classes correspondent ; précisez la classe"
					: "Classe introuvable dans l’établissement"));
			return null;
		}
		Classroom classroom = resolution.classroom();
		if (classroom == null) {
			return new Placement(resolution.schoolClassId(), null);
		}
		long occupied = occupancy.computeIfAbsent(classroom.id(), enrollmentRepository::countByClassroomId);
		if (occupied >= classroom.maxStudents()) {
			// Salle pleine : l’élève garde sa classe et sera affecté plus tard.
			return new Placement(resolution.schoolClassId(), null);
		}
		occupancy.put(classroom.id(), occupied + 1);
		return new Placement(resolution.schoolClassId(), classroom.id());
	}

	private static void checkDuplicate(StudentImportRow row, LocalDate dateOfBirth, Set<String> existingStudents,
		Map<String, Integer> studentLines, List<StudentImportError> errors) {
		String key = studentKey(row.get(StudentImportColumn.STUDENT_LAST_NAME),
			row.get(StudentImportColumn.STUDENT_FIRST_NAME), dateOfBirth);
		Integer firstLine = studentLines.putIfAbsent(key, row.line());
		if (firstLine != null) {
			errors.add(new StudentImportError(row.line(), null, Code.DUPLICATE_IN_FILE,
				"Élève déjà présent ligne " + firstLine + " (mêmes nom, prénom et date de naissance)"));
		} else if (existingStudents.contains(key)) {
			errors.add(new StudentImportError(row.line(), null, Code.STUDENT_ALREADY_EXISTS,
				"Un élève de l’établissement porte déjà ces nom, prénom et date de naissance"));
		}
	}

	private static String studentKey(String lastName, String firstName, LocalDate dateOfBirth) {
		return ImportText.normalize(lastName) + "|" + ImportText.normalize(firstName) + "|" + dateOfBirth;
	}

	/** Valeur exploitable ; une cellule trop longue est déjà signalée. */
	private static String usable(StudentImportRow row, StudentImportColumn column) {
		String value = row.get(column);
		return value == null || value.length() > column.maxLength() ? null : value;
	}

	private static StudentImportError error(StudentImportRow row, StudentImportColumn column, Code code, String message) {
		return new StudentImportError(row.line(), column.header(), code, message);
	}

	private static InvalidStudentImportRowsException invalid(int line, StudentImportColumn column, Code code,
		String message) {
		return new InvalidStudentImportRowsException(List.of(new StudentImportError(line, column.header(), code, message)));
	}
}
