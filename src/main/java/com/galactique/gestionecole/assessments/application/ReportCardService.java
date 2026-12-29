package com.galactique.gestionecole.assessments.application;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.notifications.application.GuardianNotice;
import com.galactique.gestionecole.assessments.application.GradeException.Reason;
import com.galactique.gestionecole.assessments.domain.GradeRepository;
import com.galactique.gestionecole.assessments.domain.GradeRepository.ClassSubject;
import com.galactique.gestionecole.assessments.domain.GradeRepository.Council;
import com.galactique.gestionecole.assessments.domain.GradeRepository.PublishedCard;
import com.galactique.gestionecole.assessments.domain.GradeRepository.Room;
import com.galactique.gestionecole.assessments.domain.GradeRepository.RosterStudent;
import com.galactique.gestionecole.assessments.domain.GradingSettings;
import com.galactique.gestionecole.assessments.domain.ReportCard;
import com.galactique.gestionecole.documents.application.DocumentBrandingService;
import com.galactique.gestionecole.documents.application.DocumentType;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;

import tools.jackson.databind.ObjectMapper;

/** Résultats d'une salle pour une période ou un trimestre, conseil de classe et bulletins publiés. */
@Service
public class ReportCardService {
	/** {@code published} : les bulletins affichés sont ceux remis aux parents, sinon un calcul provisoire. */
	public record ClassResults(Room room, UUID scopeId, String scopeName, boolean published, List<ReportCard> cards) { }

	/** Bulletin publié avec son contenu relu. */
	public record IssuedCard(PublishedCard card, ReportCard content) { }

	public record Pdf(String fileName, byte[] content) { }

	private record Scope(UUID id, String name, List<GradingSettings.WeightedPeriod> periods, LocalDate from, LocalDate to) { }

	private final GradeRepository grades;
	private final GradeAccess access;
	private final ReportCardPdfRenderer renderer;
	private final DocumentBrandingService branding;
	private final EstablishmentRepository establishments;
	private final ObjectMapper json;
	private final Clock clock;
	private final org.springframework.context.ApplicationEventPublisher events;

	public ReportCardService(GradeRepository grades, GradeAccess access, ReportCardPdfRenderer renderer,
		DocumentBrandingService branding, EstablishmentRepository establishments, ObjectMapper json, Clock clock,
		org.springframework.context.ApplicationEventPublisher events) {
		this.events = events;
		this.grades = grades;
		this.access = access;
		this.renderer = renderer;
		this.branding = branding;
		this.establishments = establishments;
		this.json = json;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public ClassResults results(UUID establishmentId, UUID academicYearId, UUID classroomId, UUID scopeId, GradeActor actor) {
		Room room = access.requireRoom(establishmentId, academicYearId, classroomId, actor);
		return results(establishmentId, academicYearId, room, scopeId);
	}

	@Transactional
	public ClassResults saveCouncil(UUID establishmentId, UUID academicYearId, UUID classroomId, UUID scopeId, Map<UUID, Council> entries,
		GradeActor actor) {
		Room room = access.requireRoom(establishmentId, academicYearId, classroomId, actor);
		scope(academicYearId, scopeId);
		grades.lockRoom(classroomId);
		requireUnpublished(classroomId, scopeId);
		var roster = grades.findRoster(academicYearId, classroomId).stream().map(RosterStudent::id).collect(Collectors.toSet());
		if (!roster.containsAll(entries.keySet())) {
			throw GradeException.invalid("Every student must be enrolled in the classroom");
		}
		grades.saveCouncil(scopeId, classroomId, entries, actor.username(), clock.instant());
		return results(establishmentId, academicYearId, room, scopeId);
	}

	/** Fige les bulletins et les ouvre aux parents. Les notes des périodes concernées sont alors verrouillées. */
	@Transactional
	public ClassResults publish(UUID establishmentId, UUID academicYearId, UUID classroomId, UUID scopeId, GradeActor actor) {
		Room room = access.requireRoom(establishmentId, academicYearId, classroomId, actor);
		grades.lockRoom(classroomId);
		requireUnpublished(classroomId, scopeId);
		var results = results(establishmentId, academicYearId, room, scopeId);
		if (results.cards().stream().allMatch(card -> card.average() == null)) {
			throw new GradeException(Reason.NOTHING_TO_PUBLISH, "No score is recorded for this classroom and period");
		}
		var now = clock.instant();
		for (ReportCard card : results.cards()) {
			// Identifiant stable : après une correction, le QR code d'un bulletin déjà imprimé mène à la version en vigueur.
			UUID id = UUID.nameUUIDFromBytes((scopeId + ":" + card.studentId()).getBytes(StandardCharsets.UTF_8));
			grades.publish(new PublishedCard(id, establishmentId, academicYearId, classroomId, card.studentId(), scopeId, results.scopeName(),
				card.average(), card.rank(), card.rankedCount(), card.scale(), json.writeValueAsString(card), actor.username(), now));
			if (card.average() != null) {
				events.publishEvent(new GuardianNotice(establishmentId, card.studentId(), GuardianNotice.Kind.REPORT_CARD,
					"Le bulletin de {eleve} (" + results.scopeName() + ") est disponible dans l’application.", id.toString()));
			}
		}
		return results(establishmentId, academicYearId, room, scopeId);
	}

	/** Retire les bulletins aux parents pour corriger une note ou une appréciation. */
	@Transactional
	public ClassResults withdraw(UUID establishmentId, UUID academicYearId, UUID classroomId, UUID scopeId, GradeActor actor) {
		Room room = access.requireRoom(establishmentId, academicYearId, classroomId, actor);
		grades.lockRoom(classroomId);
		grades.withdraw(classroomId, scopeId);
		return results(establishmentId, academicYearId, room, scopeId);
	}

	/** Un bulletin ne s'imprime qu'une fois publié : un document provisoire ne doit pas circuler. */
	@Transactional
	public Pdf print(UUID establishmentId, UUID academicYearId, UUID classroomId, UUID scopeId, UUID studentId, GradeActor actor) {
		access.requireRoom(establishmentId, academicYearId, classroomId, actor);
		return pdf(grades.findPublished(establishmentId, academicYearId, classroomId, scopeId, studentId).stream().findFirst()
			.orElseThrow(GradeNotFoundException::new));
	}

	/** L'appelant a déjà vérifié le lien du tuteur avec l'élève. */
	@Transactional(readOnly = true)
	public List<IssuedCard> findForGuardian(UUID establishmentId, UUID academicYearId, UUID studentId) {
		access.requireModule(establishmentId);
		return grades.findPublished(establishmentId, academicYearId, null, null, studentId).stream()
			.map(card -> new IssuedCard(card, read(card))).toList();
	}

	/** L'appelant a déjà vérifié le lien du tuteur avec l'élève. */
	@Transactional
	public Pdf printForGuardian(UUID establishmentId, UUID academicYearId, UUID studentId, UUID reportCardId) {
		access.requireModule(establishmentId);
		return pdf(grades.findPublished(establishmentId, academicYearId, null, null, studentId).stream()
			.filter(card -> card.id().equals(reportCardId)).findFirst().orElseThrow(GradeNotFoundException::new));
	}

	private Pdf pdf(PublishedCard card) {
		var school = establishments.findById(card.establishmentId()).orElseThrow(GradeNotFoundException::new);
		var content = read(card);
		return new Pdf("bulletin-" + slug(content.studentNumber()) + "-" + slug(card.scopeName()) + ".pdf", renderer.render(content,
			school.name(), school.code(), branding.branding(card.establishmentId(), DocumentType.REPORT_CARD, card.id())));
	}

	private ReportCard read(PublishedCard card) { return json.readValue(card.content(), ReportCard.class); }

	private static String slug(String value) { return value.replaceAll("[^A-Za-z0-9._-]", "_"); }

	private void requireUnpublished(UUID classroomId, UUID scopeId) {
		if (grades.isPublished(classroomId, scopeId)) {
			throw new GradeException(Reason.GRADES_PUBLISHED, "Report cards are already published");
		}
	}

	private Scope scope(UUID academicYearId, UUID scopeId) {
		var periods = grades.findPeriods(academicYearId).stream().collect(Collectors.toMap(GradeRepository.Period::id, Function.identity()));
		var period = periods.get(scopeId);
		if (period != null) {
			return new Scope(scopeId, period.name(), List.of(new GradingSettings.WeightedPeriod(scopeId, BigDecimal.ONE)), period.startsOn(), period.endsOn());
		}
		var term = grades.findSettings(academicYearId).stream().flatMap(settings -> settings.terms().stream())
			.filter(item -> item.id().equals(scopeId)).findFirst().orElseThrow(GradeNotFoundException::new);
		var included = term.periods().stream().filter(item -> periods.containsKey(item.periodId())).toList();
		if (included.isEmpty()) {
			throw new GradeNotFoundException();
		}
		return new Scope(scopeId, term.name(), included,
			included.stream().map(item -> periods.get(item.periodId()).startsOn()).min(LocalDate::compareTo).orElseThrow(),
			included.stream().map(item -> periods.get(item.periodId()).endsOn()).max(LocalDate::compareTo).orElseThrow());
	}

	private ClassResults results(UUID establishmentId, UUID academicYearId, Room room, UUID scopeId) {
		var published = grades.findPublished(establishmentId, academicYearId, room.id(), scopeId, null);
		if (!published.isEmpty()) {
			var cards = published.stream().map(this::read).sorted(java.util.Comparator.comparing(ReportCard::lastName).thenComparing(ReportCard::firstName)).toList();
			return new ClassResults(room, scopeId, published.getFirst().scopeName(), true, cards);
		}
		Scope scope = scope(academicYearId, scopeId);
		return new ClassResults(room, scopeId, scope.name(), false, compute(establishmentId, academicYearId, room, scope));
	}

	private List<ReportCard> compute(UUID establishmentId, UUID academicYearId, Room room, Scope scope) {
		var settings = grades.findSettings(academicYearId).orElseGet(() -> GradingSettings.defaults(List.of()));
		var roster = grades.findRoster(academicYearId, room.id());
		var subjects = grades.findSubjects(establishmentId, academicYearId, room.schoolClassId());
		Map<UUID, BigDecimal> coefficients = new LinkedHashMap<>();
		subjects.forEach(subject -> coefficients.put(subject.id(), subject.coefficient() == null ? BigDecimal.ONE : subject.coefficient()));
		var periodIds = scope.periods().stream().map(GradingSettings.WeightedPeriod::periodId).toList();
		var results = ReportCardCalculator.calculate(settings.scale(), scope.periods().stream()
				.map(period -> new ReportCardCalculator.Period(period.periodId(), period.weight())).toList(), coefficients,
			roster.stream().map(RosterStudent::id).toList(), grades.findMarks(room.id(), periodIds).stream()
				.map(mark -> new ReportCardCalculator.Mark(mark.studentId(), mark.subjectId(), mark.periodId(), mark.score(), mark.maxScore(), mark.weight())).toList());
		Map<UUID, String> periodNames = grades.findPeriods(academicYearId).stream()
			.collect(Collectors.toMap(GradeRepository.Period::id, GradeRepository.Period::name));
		var teachers = grades.findTeachers(room.id());
		var absences = grades.countAbsences(academicYearId, room.id(), scope.from(), scope.to());
		var council = grades.findCouncil(scope.id(), room.id());
		List<ReportCard> cards = new ArrayList<>();
		for (RosterStudent student : roster) {
			var result = results.students().get(student.id());
			List<ReportCard.Line> lines = new ArrayList<>();
			for (ClassSubject subject : subjects) {
				var line = result.subjects().get(subject.id());
				var statistics = results.subjects().get(subject.id());
				if (statistics.count() == 0) {
					continue;
				}
				lines.add(new ReportCard.Line(subject.id(), subject.name(), teachers.get(subject.id()), coefficients.get(subject.id()),
					scope.periods().size() == 1 ? List.of() : periodIds.stream()
						.map(period -> new ReportCard.PeriodAverage(periodNames.get(period), line.periods().get(period))).toList(),
					line.average(), line.points(), line.rank(), statistics.average(), statistics.lowest(), statistics.highest(),
					settings.mention(line.average())));
			}
			int[] days = absences.getOrDefault(student.id(), new int[2]);
			var decision = council.getOrDefault(student.id(), new Council(null, null));
			cards.add(new ReportCard(student.id(), student.studentNumber(), student.nationalStudentNumber(), student.firstName(), student.lastName(),
				student.gender(), student.dateOfBirth(), student.repeating(), room.className(), room.name(), room.academicYearName(), scope.name(),
				settings.scale(), settings.passingAverage(), lines, result.points(), result.coefficients(), result.average(), result.rank(),
				results.overall().count(), roster.size(), results.overall().average(), results.overall().lowest(), results.overall().highest(),
				settings.mention(result.average()), days[0], days[1], decision.appreciation(), decision.decision()));
		}
		return cards;
	}
}
