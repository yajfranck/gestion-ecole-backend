package com.galactique.gestionecole.assessments.infrastructure.persistence;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Repository;

import com.galactique.gestionecole.assessments.domain.Assessment;
import com.galactique.gestionecole.assessments.domain.GradeRepository;
import com.galactique.gestionecole.assessments.domain.GradingSettings;

@Repository
public class JdbcGradeRepository implements GradeRepository {
	private final NamedParameterJdbcTemplate jdbc;

	public JdbcGradeRepository(NamedParameterJdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public Optional<Room> findRoom(UUID establishmentId, UUID academicYearId, UUID classroomId) {
		return jdbc.query("""
			SELECT r.id, r.name, c.id AS class_id, c.name AS class_name, c.series, y.name AS year_name, y.starts_on, y.ends_on
			FROM classrooms r JOIN school_classes c ON c.id = r.school_class_id JOIN academic_years y ON y.id = r.academic_year_id
			WHERE r.id = :room AND r.establishment_id = :school AND r.academic_year_id = :year
			""", new MapSqlParameterSource("room", classroomId).addValue("school", establishmentId).addValue("year", academicYearId),
			(rs, row) -> new Room(uuid(rs, "id"), rs.getString("name"), uuid(rs, "class_id"), rs.getString("series") == null
				? rs.getString("class_name") : rs.getString("class_name") + " " + rs.getString("series"), rs.getString("year_name"),
				rs.getObject("starts_on", LocalDate.class), rs.getObject("ends_on", LocalDate.class))).stream().findFirst();
	}

	@Override
	public void lockRoom(UUID classroomId) {
		jdbc.queryForList("SELECT id FROM classrooms WHERE id = :room FOR UPDATE", Map.of("room", classroomId), UUID.class);
	}

	@Override
	public Optional<GradingSettings> findSettings(UUID academicYearId) {
		var year = Map.of("year", academicYearId);
		return jdbc.query("SELECT scale, passing_average FROM grading_settings WHERE academic_year_id = :year", year,
			(rs, row) -> new BigDecimal[] {rs.getBigDecimal(1), rs.getBigDecimal(2)}).stream().findFirst()
			.map(values -> new GradingSettings(values[0], values[1],
				jdbc.query("SELECT minimum, label FROM grading_mentions WHERE academic_year_id = :year", year,
					(rs, row) -> new GradingSettings.Mention(rs.getBigDecimal(1), rs.getString(2))), findTerms(academicYearId)));
	}

	private List<GradingSettings.Term> findTerms(UUID academicYearId) {
		Map<UUID, GradingSettings.Term> terms = new LinkedHashMap<>();
		jdbc.query("""
			SELECT t.id, t.name, p.period_id, p.weight FROM grading_terms t JOIN grading_term_periods p ON p.term_id = t.id
			 JOIN academic_periods a ON a.id = p.period_id WHERE t.academic_year_id = :year ORDER BY t.sort_order, a.starts_on, a.name
			""", Map.of("year", academicYearId), rs -> {
				terms.computeIfAbsent(uuid(rs, "id"), id -> new GradingSettings.Term(id, name(rs), new java.util.ArrayList<>()))
					.periods().add(new GradingSettings.WeightedPeriod(uuid(rs, "period_id"), rs.getBigDecimal("weight")));
			});
		return List.copyOf(terms.values());
	}

	@Override
	public void saveSettings(UUID establishmentId, UUID academicYearId, GradingSettings settings, String username, Instant at) {
		var year = new MapSqlParameterSource("year", academicYearId).addValue("school", establishmentId)
			.addValue("scale", settings.scale()).addValue("passing", settings.passingAverage()).addValue("by", username).addValue("at", utc(at));
		jdbc.update("DELETE FROM grading_mentions WHERE academic_year_id = :year", year);
		jdbc.update("DELETE FROM grading_term_periods WHERE term_id IN (SELECT id FROM grading_terms WHERE academic_year_id = :year)", year);
		jdbc.update("DELETE FROM grading_terms WHERE academic_year_id = :year", year);
		if (jdbc.update("UPDATE grading_settings SET scale = :scale, passing_average = :passing, updated_by = :by, updated_at = :at "
			+ "WHERE academic_year_id = :year", year) == 0) {
			jdbc.update("INSERT INTO grading_settings (academic_year_id, establishment_id, scale, passing_average, updated_by, updated_at) "
				+ "VALUES (:year, :school, :scale, :passing, :by, :at)", year);
		}
		settings.mentions().forEach(mention -> jdbc.update("INSERT INTO grading_mentions (academic_year_id, minimum, label) VALUES (:year, :min, :label)",
			new MapSqlParameterSource("year", academicYearId).addValue("min", mention.minimum()).addValue("label", mention.label())));
		int order = 0;
		for (var term : settings.terms()) {
			jdbc.update("INSERT INTO grading_terms (id, academic_year_id, name, sort_order) VALUES (:id, :year, :name, :order)",
				new MapSqlParameterSource("id", term.id()).addValue("year", academicYearId).addValue("name", term.name()).addValue("order", order++));
			term.periods().forEach(period -> jdbc.update("INSERT INTO grading_term_periods (period_id, term_id, weight) VALUES (:period, :term, :weight)",
				new MapSqlParameterSource("period", period.periodId()).addValue("term", term.id()).addValue("weight", period.weight())));
		}
	}

	@Override
	public List<Period> findPeriods(UUID academicYearId) {
		return jdbc.query("SELECT id, name, starts_on, ends_on FROM academic_periods WHERE academic_year_id = :year AND enabled = TRUE "
			+ "ORDER BY starts_on, name", Map.of("year", academicYearId), (rs, row) -> new Period(uuid(rs, "id"), rs.getString("name"),
				rs.getObject("starts_on", LocalDate.class), rs.getObject("ends_on", LocalDate.class)));
	}

	@Override
	public List<ClassSubject> findSubjects(UUID establishmentId, UUID academicYearId, UUID schoolClassId) {
		return jdbc.query("""
			SELECT s.id, s.name, k.coefficient FROM school_class_subjects cs JOIN subjects s ON s.id = cs.subject_id
			 LEFT JOIN subject_coefficients k ON k.school_class_id = cs.school_class_id AND k.subject_id = cs.subject_id AND k.academic_year_id = :year
			WHERE cs.school_class_id = :class AND cs.establishment_id = :school AND cs.enabled = TRUE AND s.enabled = TRUE ORDER BY s.name
			""", new MapSqlParameterSource("class", schoolClassId).addValue("school", establishmentId).addValue("year", academicYearId),
			(rs, row) -> new ClassSubject(uuid(rs, "id"), rs.getString("name"), rs.getBigDecimal("coefficient")));
	}

	@Override
	public void saveCoefficients(UUID academicYearId, UUID schoolClassId, Map<UUID, BigDecimal> coefficients) {
		var scope = new MapSqlParameterSource("year", academicYearId).addValue("class", schoolClassId);
		jdbc.update("DELETE FROM subject_coefficients WHERE academic_year_id = :year AND school_class_id = :class", scope);
		coefficients.forEach((subject, value) -> jdbc.update("INSERT INTO subject_coefficients (academic_year_id, school_class_id, subject_id, coefficient) "
			+ "VALUES (:year, :class, :subject, :value)", new MapSqlParameterSource("year", academicYearId).addValue("class", schoolClassId)
				.addValue("subject", subject).addValue("value", value)));
	}

	@Override
	public Map<UUID, String> findTeachers(UUID classroomId) {
		Map<UUID, String> teachers = new LinkedHashMap<>();
		jdbc.query("SELECT t.subject_id, e.first_name, e.last_name FROM classroom_subject_teachers t JOIN employees e ON e.id = t.employee_id "
			+ "WHERE t.classroom_id = :room", Map.of("room", classroomId),
			rs -> { teachers.put(uuid(rs, "subject_id"), rs.getString("last_name") + " " + rs.getString("first_name")); });
		return teachers;
	}

	@Override
	public boolean teaches(String username, UUID classroomId, UUID subjectId) {
		return jdbc.queryForObject("""
			SELECT COUNT(*) FROM classroom_subject_teachers t JOIN employees e ON e.id = t.employee_id JOIN security_user_accounts u ON u.id = e.user_account_id
			WHERE t.classroom_id = :room AND t.subject_id = :subject AND e.enabled = TRUE AND u.username = :user
			""", new MapSqlParameterSource("room", classroomId).addValue("subject", subjectId).addValue("user", username), Integer.class) > 0;
	}

	@Override
	public List<RosterStudent> findRoster(UUID academicYearId, UUID classroomId) {
		return jdbc.query("""
			SELECT s.id, s.student_number, s.national_student_number, s.first_name, s.last_name, s.gender, s.date_of_birth, n.repeating
			FROM enrollments n JOIN students s ON s.id = n.student_id
			WHERE n.classroom_id = :room AND n.academic_year_id = :year AND n.status = 'ACTIVE' ORDER BY s.last_name, s.first_name, s.id
			""", new MapSqlParameterSource("room", classroomId).addValue("year", academicYearId), (rs, row) -> new RosterStudent(uuid(rs, "id"),
				rs.getString("student_number"), rs.getString("national_student_number"), rs.getString("first_name"), rs.getString("last_name"),
				rs.getString("gender"), rs.getObject("date_of_birth", LocalDate.class), (Boolean) rs.getObject("repeating")));
	}

	@Override
	public List<Assessment> findAssessments(UUID classroomId, UUID periodId, UUID subjectId) {
		return jdbc.query(ASSESSMENT + " WHERE a.classroom_id = :room AND a.period_id = :period"
			+ (subjectId == null ? "" : " AND a.subject_id = :subject") + " ORDER BY a.assessed_on, a.title, a.id",
			new MapSqlParameterSource("room", classroomId).addValue("period", periodId).addValue("subject", subjectId), JdbcGradeRepository::assessment);
	}

	@Override
	public Optional<Assessment> findAssessment(UUID establishmentId, UUID academicYearId, UUID assessmentId) {
		return jdbc.query(ASSESSMENT + " WHERE a.id = :id AND a.establishment_id = :school AND a.academic_year_id = :year",
			new MapSqlParameterSource("id", assessmentId).addValue("school", establishmentId).addValue("year", academicYearId),
			JdbcGradeRepository::assessment).stream().findFirst();
	}

	@Override
	public void insertAssessment(Assessment value, String username, Instant at) {
		jdbc.update("""
			INSERT INTO assessments (id, establishment_id, academic_year_id, classroom_id, subject_id, period_id, title, assessed_on,
			 max_score, weight, version, created_by, updated_by, updated_at)
			VALUES (:id, :school, :year, :room, :subject, :period, :title, :on, :max, :weight, 0, :by, :by, :at)
			""", parameters(value, username, at));
	}

	@Override
	public void updateAssessment(Assessment value, String username, Instant at) {
		jdbc.update("UPDATE assessments SET title = :title, assessed_on = :on, max_score = :max, weight = :weight, updated_by = :by, "
			+ "updated_at = :at, version = version + 1 WHERE id = :id", parameters(value, username, at));
	}

	@Override
	public void deleteAssessment(UUID assessmentId) {
		jdbc.update("DELETE FROM assessment_scores WHERE assessment_id = :id", Map.of("id", assessmentId));
		jdbc.update("DELETE FROM assessments WHERE id = :id", Map.of("id", assessmentId));
	}

	@Override
	public Map<UUID, Score> findScores(UUID assessmentId) {
		Map<UUID, Score> scores = new LinkedHashMap<>();
		jdbc.query("SELECT student_id, score, absent FROM assessment_scores WHERE assessment_id = :id", Map.of("id", assessmentId),
			rs -> { scores.put(uuid(rs, "student_id"), new Score(rs.getBigDecimal("score"), rs.getBoolean("absent"))); });
		return scores;
	}

	@Override
	public boolean incrementVersion(UUID assessmentId, long expected, String username, Instant at) {
		return jdbc.update("UPDATE assessments SET version = version + 1, updated_by = :by, updated_at = :at WHERE id = :id AND version = :expected",
			new MapSqlParameterSource("id", assessmentId).addValue("expected", expected).addValue("by", username).addValue("at", utc(at))) == 1;
	}

	@Override
	public void saveScores(UUID assessmentId, Map<UUID, Score> scores, String username, Instant at) {
		SqlParameterSource[] all = scores.entrySet().stream().map(entry -> new MapSqlParameterSource("id", assessmentId)
			.addValue("student", entry.getKey()).addValue("score", entry.getValue().value()).addValue("absent", entry.getValue().absent())
			.addValue("by", username).addValue("at", utc(at))).toArray(SqlParameterSource[]::new);
		jdbc.batchUpdate("DELETE FROM assessment_scores WHERE assessment_id = :id AND student_id = :student", all);
		SqlParameterSource[] filled = java.util.Arrays.stream(all).filter(row -> row.getValue("score") != null
			|| Boolean.TRUE.equals(row.getValue("absent"))).toArray(SqlParameterSource[]::new);
		jdbc.batchUpdate("INSERT INTO assessment_scores (assessment_id, student_id, score, absent, updated_by, updated_at) "
			+ "VALUES (:id, :student, :score, :absent, :by, :at)", filled);
	}

	@Override
	public List<RecordedMark> findMarks(UUID classroomId, Collection<UUID> periodIds) {
		return jdbc.query("""
			SELECT s.student_id, a.subject_id, a.period_id, s.score, a.max_score, a.weight
			FROM assessment_scores s JOIN assessments a ON a.id = s.assessment_id
			WHERE a.classroom_id = :room AND a.period_id IN (:periods) AND s.score IS NOT NULL
			""", new MapSqlParameterSource("room", classroomId).addValue("periods", periodIds), (rs, row) -> new RecordedMark(
				uuid(rs, "student_id"), uuid(rs, "subject_id"), uuid(rs, "period_id"), rs.getBigDecimal("score"), rs.getBigDecimal("max_score"),
				rs.getBigDecimal("weight")));
	}

	@Override
	public Map<UUID, int[]> countAbsences(UUID academicYearId, UUID classroomId, LocalDate from, LocalDate to) {
		Map<UUID, int[]> counts = new LinkedHashMap<>();
		jdbc.query("""
			SELECT n.student_id, SUM(CASE WHEN r.absence_justified THEN 1 ELSE 0 END) AS justified,
			 SUM(CASE WHEN r.absence_justified THEN 0 ELSE 1 END) AS unjustified
			FROM attendance_records r JOIN enrollments n ON n.id = r.enrollment_id
			WHERE n.classroom_id = :room AND n.academic_year_id = :year AND r.status = 'ABSENT' AND r.attendance_date BETWEEN :from AND :to
			GROUP BY n.student_id
			""", new MapSqlParameterSource("room", classroomId).addValue("year", academicYearId).addValue("from", from).addValue("to", to),
			rs -> { counts.put(uuid(rs, "student_id"), new int[] {rs.getInt("justified"), rs.getInt("unjustified")}); });
		return counts;
	}

	@Override
	public Map<UUID, Council> findCouncil(UUID scopeId, UUID classroomId) {
		Map<UUID, Council> entries = new LinkedHashMap<>();
		jdbc.query("SELECT student_id, appreciation, decision FROM class_council_entries WHERE scope_id = :scope AND classroom_id = :room",
			new MapSqlParameterSource("scope", scopeId).addValue("room", classroomId),
			rs -> { entries.put(uuid(rs, "student_id"), new Council(rs.getString("appreciation"), rs.getString("decision"))); });
		return entries;
	}

	@Override
	public void saveCouncil(UUID scopeId, UUID classroomId, Map<UUID, Council> entries, String username, Instant at) {
		SqlParameterSource[] all = entries.entrySet().stream().map(entry -> new MapSqlParameterSource("scope", scopeId)
			.addValue("room", classroomId).addValue("student", entry.getKey()).addValue("appreciation", entry.getValue().appreciation())
			.addValue("decision", entry.getValue().decision()).addValue("by", username).addValue("at", utc(at))).toArray(SqlParameterSource[]::new);
		jdbc.batchUpdate("DELETE FROM class_council_entries WHERE scope_id = :scope AND student_id = :student", all);
		jdbc.batchUpdate("INSERT INTO class_council_entries (scope_id, student_id, classroom_id, appreciation, decision, updated_by, updated_at) "
			+ "VALUES (:scope, :student, :room, :appreciation, :decision, :by, :at)", all);
	}

	@Override
	public boolean isPublished(UUID classroomId, UUID scopeId) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM report_cards WHERE classroom_id = :room AND scope_id = :scope AND published = TRUE",
			new MapSqlParameterSource("room", classroomId).addValue("scope", scopeId), Integer.class) > 0;
	}

	@Override
	public boolean isPeriodPublished(UUID classroomId, UUID periodId) {
		return jdbc.queryForObject("""
			SELECT COUNT(*) FROM report_cards WHERE classroom_id = :room AND published = TRUE
			 AND (scope_id = :period OR scope_id IN (SELECT term_id FROM grading_term_periods WHERE period_id = :period))
			""", new MapSqlParameterSource("room", classroomId).addValue("period", periodId), Integer.class) > 0;
	}

	@Override
	public boolean termExists(UUID termId) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM grading_terms WHERE id = :id", Map.of("id", termId), Integer.class) > 0;
	}

	@Override
	public List<UUID> findPublishedScopes(UUID academicYearId) {
		return jdbc.queryForList("SELECT DISTINCT scope_id FROM report_cards WHERE academic_year_id = :year AND published = TRUE",
			Map.of("year", academicYearId), UUID.class);
	}

	@Override
	public void publish(PublishedCard card) {
		var values = new MapSqlParameterSource("id", card.id()).addValue("school", card.establishmentId()).addValue("year", card.academicYearId())
			.addValue("room", card.classroomId()).addValue("student", card.studentId()).addValue("scope", card.scopeId())
			.addValue("name", card.scopeName()).addValue("average", card.average()).addValue("rank", card.rank())
			.addValue("count", card.rankedCount()).addValue("scale", card.scale()).addValue("content", card.content())
			.addValue("by", card.publishedBy()).addValue("at", utc(card.publishedAt()));
		if (jdbc.update("UPDATE report_cards SET classroom_id = :room, scope_name = :name, average = :average, rank_position = :rank, "
			+ "ranked_count = :count, scale = :scale, content = :content, published = TRUE, published_by = :by, published_at = :at WHERE id = :id", values) == 0) {
			jdbc.update("""
				INSERT INTO report_cards (id, establishment_id, academic_year_id, classroom_id, student_id, scope_id, scope_name, average,
				 rank_position, ranked_count, scale, content, published, published_by, published_at)
				VALUES (:id, :school, :year, :room, :student, :scope, :name, :average, :rank, :count, :scale, :content, TRUE, :by, :at)
				""", values);
		}
	}

	@Override
	public void withdraw(UUID classroomId, UUID scopeId) {
		jdbc.update("UPDATE report_cards SET published = FALSE WHERE classroom_id = :room AND scope_id = :scope",
			new MapSqlParameterSource("room", classroomId).addValue("scope", scopeId));
	}

	@Override
	public List<PublishedCard> findPublished(UUID establishmentId, UUID academicYearId, UUID classroomId, UUID scopeId, UUID studentId) {
		return jdbc.query("SELECT * FROM report_cards WHERE establishment_id = :school AND academic_year_id = :year AND published = TRUE"
			+ (classroomId == null ? "" : " AND classroom_id = :room") + (scopeId == null ? "" : " AND scope_id = :scope")
			+ (studentId == null ? "" : " AND student_id = :student") + " ORDER BY published_at DESC, id",
			new MapSqlParameterSource("school", establishmentId).addValue("year", academicYearId).addValue("room", classroomId)
				.addValue("scope", scopeId).addValue("student", studentId), (rs, row) -> new PublishedCard(uuid(rs, "id"),
				uuid(rs, "establishment_id"), uuid(rs, "academic_year_id"), uuid(rs, "classroom_id"), uuid(rs, "student_id"), uuid(rs, "scope_id"),
				rs.getString("scope_name"), rs.getBigDecimal("average"), (Integer) rs.getObject("rank_position"), rs.getInt("ranked_count"),
				rs.getBigDecimal("scale"), rs.getString("content"), rs.getString("published_by"),
				rs.getObject("published_at", OffsetDateTime.class).toInstant()));
	}

	private static final String ASSESSMENT = "SELECT a.*, (SELECT COUNT(*) FROM assessment_scores s WHERE s.assessment_id = a.id) AS recorded FROM assessments a";

	private static Assessment assessment(ResultSet rs, int row) throws SQLException {
		return new Assessment(uuid(rs, "id"), uuid(rs, "establishment_id"), uuid(rs, "academic_year_id"), uuid(rs, "classroom_id"),
			uuid(rs, "subject_id"), uuid(rs, "period_id"), rs.getString("title"), rs.getObject("assessed_on", LocalDate.class),
			rs.getBigDecimal("max_score"), rs.getBigDecimal("weight"), rs.getLong("version"), rs.getInt("recorded"));
	}

	private static MapSqlParameterSource parameters(Assessment value, String username, Instant at) {
		return new MapSqlParameterSource("id", value.id()).addValue("school", value.establishmentId()).addValue("year", value.academicYearId())
			.addValue("room", value.classroomId()).addValue("subject", value.subjectId()).addValue("period", value.periodId())
			.addValue("title", value.title()).addValue("on", value.assessedOn()).addValue("max", value.maxScore())
			.addValue("weight", value.weight()).addValue("by", username).addValue("at", utc(at));
	}

	private static String name(ResultSet rs) {
		try {
			return rs.getString("name");
		} catch (SQLException exception) {
			throw new IllegalStateException(exception);
		}
	}

	private static UUID uuid(ResultSet rs, String column) throws SQLException { return rs.getObject(column, UUID.class); }

	private static OffsetDateTime utc(Instant at) { return OffsetDateTime.ofInstant(at, ZoneOffset.UTC); }
}
