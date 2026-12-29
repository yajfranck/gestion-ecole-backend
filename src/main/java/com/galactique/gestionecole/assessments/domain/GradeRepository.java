package com.galactique.gestionecole.assessments.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public interface GradeRepository {
	record Room(UUID id, String name, UUID schoolClassId, String className, String academicYearName, LocalDate startsOn, LocalDate endsOn) { }

	record Period(UUID id, String name, LocalDate startsOn, LocalDate endsOn) { }

	/** {@code coefficient} est null tant que l'école ne l'a pas fixé ; il vaut alors 1. */
	record ClassSubject(UUID id, String name, BigDecimal coefficient) { }

	record RosterStudent(UUID id, String studentNumber, String nationalStudentNumber, String firstName, String lastName, String gender,
		LocalDate dateOfBirth, Boolean repeating) { }

	record Score(BigDecimal value, boolean absent) { }

	record RecordedMark(UUID studentId, UUID subjectId, UUID periodId, BigDecimal score, BigDecimal maxScore, BigDecimal weight) { }

	record Council(String appreciation, String decision) { }

	record PublishedCard(UUID id, UUID establishmentId, UUID academicYearId, UUID classroomId, UUID studentId, UUID scopeId,
		String scopeName, BigDecimal average, Integer rank, int rankedCount, BigDecimal scale, String content, String publishedBy,
		Instant publishedAt) { }

	Optional<Room> findRoom(UUID establishmentId, UUID academicYearId, UUID classroomId);

	/** Sérialise la saisie des notes et la publication d'une même salle. */
	void lockRoom(UUID classroomId);

	Optional<GradingSettings> findSettings(UUID academicYearId);

	void saveSettings(UUID establishmentId, UUID academicYearId, GradingSettings settings, String username, Instant at);

	List<Period> findPeriods(UUID academicYearId);

	List<ClassSubject> findSubjects(UUID establishmentId, UUID academicYearId, UUID schoolClassId);

	void saveCoefficients(UUID academicYearId, UUID schoolClassId, Map<UUID, BigDecimal> coefficients);

	Map<UUID, String> findTeachers(UUID classroomId);

	boolean teaches(String username, UUID classroomId, UUID subjectId);

	List<RosterStudent> findRoster(UUID academicYearId, UUID classroomId);

	List<Assessment> findAssessments(UUID classroomId, UUID periodId, UUID subjectId);

	Optional<Assessment> findAssessment(UUID establishmentId, UUID academicYearId, UUID assessmentId);

	void insertAssessment(Assessment assessment, String username, Instant at);

	void updateAssessment(Assessment assessment, String username, Instant at);

	void deleteAssessment(UUID assessmentId);

	Map<UUID, Score> findScores(UUID assessmentId);

	/** Faux si une autre saisie a été enregistrée depuis {@code expected}. */
	boolean incrementVersion(UUID assessmentId, long expected, String username, Instant at);

	/** Remplace les notes des élèves cités ; une note vide sans absence efface la ligne. */
	void saveScores(UUID assessmentId, Map<UUID, Score> scores, String username, Instant at);

	List<RecordedMark> findMarks(UUID classroomId, Collection<UUID> periodIds);

	/** Jours d'absence par élève : justifiés, puis non justifiés. */
	Map<UUID, int[]> countAbsences(UUID academicYearId, UUID classroomId, LocalDate from, LocalDate to);

	Map<UUID, Council> findCouncil(UUID scopeId, UUID classroomId);

	void saveCouncil(UUID scopeId, UUID classroomId, Map<UUID, Council> entries, String username, Instant at);

	boolean isPublished(UUID classroomId, UUID scopeId);

	/** Vrai si un bulletin publié utilise cette période, directement ou par son trimestre. */
	boolean isPeriodPublished(UUID classroomId, UUID periodId);

	boolean termExists(UUID termId);

	List<UUID> findPublishedScopes(UUID academicYearId);

	void publish(PublishedCard card);

	/** Le bulletin est conservé, mais n'est plus visible des parents ni valable à la vérification. */
	void withdraw(UUID classroomId, UUID scopeId);

	/** Les critères null ne filtrent pas. */
	List<PublishedCard> findPublished(UUID establishmentId, UUID academicYearId, UUID classroomId, UUID scopeId, UUID studentId);
}
