package com.galactique.gestionecole.assessments.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.assessments.application.GradeException.Reason;
import com.galactique.gestionecole.assessments.domain.Assessment;
import com.galactique.gestionecole.assessments.domain.GradeRepository;
import com.galactique.gestionecole.assessments.domain.GradeRepository.RosterStudent;
import com.galactique.gestionecole.assessments.domain.GradeRepository.Score;

/** Évaluations et notes. L'enseignant n'écrit que dans les matières qu'il enseigne dans la salle. */
@Service
public class AssessmentService {
	public record Input(UUID subjectId, UUID periodId, String title, LocalDate assessedOn, BigDecimal maxScore, BigDecimal weight) { }

	/** {@code score} est null tant que rien n'est saisi pour l'élève. */
	public record StudentScore(RosterStudent student, Score score) { }

	public record ScoreSheet(Assessment assessment, List<StudentScore> scores) { }

	private static final BigDecimal MAX_VALUE = new BigDecimal("1000");

	private final GradeRepository grades;
	private final GradeAccess access;
	private final Clock clock;

	public AssessmentService(GradeRepository grades, GradeAccess access, Clock clock) {
		this.grades = grades;
		this.access = access;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public List<Assessment> find(UUID establishmentId, UUID academicYearId, UUID classroomId, UUID periodId, UUID subjectId, GradeActor actor) {
		access.requireRoom(establishmentId, academicYearId, classroomId, actor);
		return grades.findAssessments(classroomId, periodId, subjectId);
	}

	@Transactional
	public Assessment create(UUID establishmentId, UUID academicYearId, UUID classroomId, Input input, GradeActor actor) {
		var room = access.requireRoom(establishmentId, academicYearId, classroomId, actor);
		if (grades.findSubjects(establishmentId, academicYearId, room.schoolClassId()).stream().noneMatch(subject -> subject.id().equals(input.subjectId()))
			|| grades.findPeriods(academicYearId).stream().noneMatch(period -> period.id().equals(input.periodId()))) {
			throw new GradeNotFoundException();
		}
		requireWritable(classroomId, input.subjectId(), input.periodId(), actor);
		validate(input, room);
		var assessment = new Assessment(UUID.randomUUID(), establishmentId, academicYearId, classroomId, input.subjectId(), input.periodId(),
			input.title().strip(), input.assessedOn(), input.maxScore(), input.weight(), 0, 0);
		grades.insertAssessment(assessment, actor.username(), clock.instant());
		return assessment;
	}

	/** La matière et la période ne changent pas : les notes déjà saisies leur appartiennent. */
	@Transactional
	public Assessment update(UUID establishmentId, UUID academicYearId, UUID assessmentId, Input input, GradeActor actor) {
		var current = require(establishmentId, academicYearId, assessmentId, actor);
		var room = access.requireRoom(establishmentId, academicYearId, current.classroomId(), actor);
		requireWritable(current.classroomId(), current.subjectId(), current.periodId(), actor);
		validate(input, room);
		if (grades.findScores(assessmentId).values().stream().anyMatch(score -> score.value() != null && score.value().compareTo(input.maxScore()) > 0)) {
			throw GradeException.invalid("A recorded score exceeds the new maximum");
		}
		grades.updateAssessment(new Assessment(current.id(), establishmentId, academicYearId, current.classroomId(), current.subjectId(),
			current.periodId(), input.title().strip(), input.assessedOn(), input.maxScore(), input.weight(), 0, 0), actor.username(), clock.instant());
		return grades.findAssessment(establishmentId, academicYearId, assessmentId).orElseThrow(GradeNotFoundException::new);
	}

	@Transactional
	public void delete(UUID establishmentId, UUID academicYearId, UUID assessmentId, GradeActor actor) {
		var current = require(establishmentId, academicYearId, assessmentId, actor);
		requireWritable(current.classroomId(), current.subjectId(), current.periodId(), actor);
		grades.deleteAssessment(assessmentId);
	}

	@Transactional(readOnly = true)
	public ScoreSheet findScores(UUID establishmentId, UUID academicYearId, UUID assessmentId, GradeActor actor) {
		return sheet(require(establishmentId, academicYearId, assessmentId, actor));
	}

	/**
	 * Enregistre les notes citées et laisse les autres inchangées.
	 *
	 * @param expectedVersion version affichée au moment de la saisie, pour refuser d'écraser une saisie plus récente
	 */
	@Transactional
	public ScoreSheet saveScores(UUID establishmentId, UUID academicYearId, UUID assessmentId, long expectedVersion,
		Map<UUID, Score> scores, GradeActor actor) {
		var current = require(establishmentId, academicYearId, assessmentId, actor);
		requireWritable(current.classroomId(), current.subjectId(), current.periodId(), actor);
		var roster = grades.findRoster(academicYearId, current.classroomId()).stream().map(RosterStudent::id).collect(Collectors.toSet());
		if (!roster.containsAll(scores.keySet())) {
			throw GradeException.invalid("Every student must be enrolled in the classroom");
		}
		if (scores.values().stream().anyMatch(score -> score.value() != null && (score.absent() || score.value().signum() < 0
			|| score.value().compareTo(current.maxScore()) > 0 || score.value().stripTrailingZeros().scale() > 2))) {
			throw GradeException.invalid("A score must be between 0 and the maximum, with at most two decimals, and empty for an absent student");
		}
		if (!grades.incrementVersion(assessmentId, expectedVersion, actor.username(), clock.instant())) {
			throw new GradeException(Reason.SCORES_CHANGED, "Scores were changed by someone else");
		}
		grades.saveScores(assessmentId, scores, actor.username(), clock.instant());
		return sheet(grades.findAssessment(establishmentId, academicYearId, assessmentId).orElseThrow(GradeNotFoundException::new));
	}

	private ScoreSheet sheet(Assessment assessment) {
		var scores = grades.findScores(assessment.id());
		return new ScoreSheet(assessment, grades.findRoster(assessment.academicYearId(), assessment.classroomId()).stream()
			.map(student -> new StudentScore(student, scores.get(student.id()))).toList());
	}

	private Assessment require(UUID establishmentId, UUID academicYearId, UUID assessmentId, GradeActor actor) {
		access.requireYear(establishmentId, academicYearId, actor);
		return grades.findAssessment(establishmentId, academicYearId, assessmentId).orElseThrow(GradeNotFoundException::new);
	}

	private void requireWritable(UUID classroomId, UUID subjectId, UUID periodId, GradeActor actor) {
		if (!actor.supervisor() && !grades.teaches(actor.username(), classroomId, subjectId)) {
			throw new GradeException(Reason.NOT_YOUR_SUBJECT, "Only the teacher of this subject can record its scores");
		}
		grades.lockRoom(classroomId);
		if (grades.isPeriodPublished(classroomId, periodId)) {
			throw new GradeException(Reason.GRADES_PUBLISHED, "Report cards of this period are published");
		}
	}

	private static void validate(Input input, GradeRepository.Room room) {
		if (input.maxScore().signum() <= 0 || input.maxScore().compareTo(MAX_VALUE) > 0 || input.weight().signum() <= 0
			|| input.weight().compareTo(MAX_VALUE) >= 0 || input.assessedOn().isBefore(room.startsOn()) || input.assessedOn().isAfter(room.endsOn())) {
			throw GradeException.invalid("The assessment needs a date within the year, a positive maximum and a positive weight");
		}
	}
}
