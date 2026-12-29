package com.galactique.gestionecole.exams.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.galactique.gestionecole.exams.domain.ExamCandidate;
import com.galactique.gestionecole.exams.domain.ExamRepository;
import com.galactique.gestionecole.exams.domain.ExamResult;
import com.galactique.gestionecole.exams.domain.ExamSession;
import com.galactique.gestionecole.exams.domain.ExamType;
import com.galactique.gestionecole.tuition.domain.DefaultTuitionFeeType;

@Repository
public class JdbcExamRepository implements ExamRepository {
	private static final String STUDENT = """
		s.id AS student_id, s.student_number, s.national_student_number, s.first_name, s.last_name, s.gender, s.date_of_birth, s.place_of_birth,
		c.name AS class_name, c.series AS class_series, r.name AS room_name, n.status AS enrollment_status
		""";
	private static final String ENROLLMENT = """
		 LEFT JOIN enrollments n ON n.student_id = s.id AND n.academic_year_id = :year
		 LEFT JOIN school_classes c ON c.id = n.school_class_id LEFT JOIN classrooms r ON r.id = n.classroom_id
		""";
	private final NamedParameterJdbcTemplate jdbc;

	public JdbcExamRepository(NamedParameterJdbcTemplate jdbc) { this.jdbc = jdbc; }

	@Override
	public List<ExamSession> findSessions(UUID establishmentId, UUID academicYearId) { return sessions(establishmentId, academicYearId, null); }

	@Override
	public Optional<ExamSession> findSession(UUID establishmentId, UUID academicYearId, UUID sessionId) {
		return sessions(establishmentId, academicYearId, sessionId).stream().findFirst();
	}

	private List<ExamSession> sessions(UUID establishmentId, UUID academicYearId, UUID sessionId) {
		var scope = new MapSqlParameterSource("school", establishmentId).addValue("year", academicYearId).addValue("id", sessionId);
		String where = " WHERE x.establishment_id = :school AND x.academic_year_id = :year" + (sessionId == null ? "" : " AND x.id = :id");
		Map<UUID, List<ExamSession.Document>> documents = new HashMap<>();
		jdbc.query("SELECT d.id, d.session_id, d.label FROM exam_session_documents d JOIN exam_sessions x ON x.id = d.session_id" + where
			+ " ORDER BY d.sort_order", scope, rs -> {
				documents.computeIfAbsent(uuid(rs, "session_id"), key -> new ArrayList<>()).add(new ExamSession.Document(uuid(rs, "id"), rs.getString("label")));
			});
		return jdbc.query("""
			SELECT x.id, x.exam_type, x.name, x.registration_deadline, x.starts_on, x.fee_type_id, t.name AS fee_type_name, COUNT(k.id) AS candidates, COUNT(k.submitted_on) AS submitted,
			 COUNT(CASE WHEN k.result = 'ADMITTED' THEN 1 END) AS admitted, COUNT(CASE WHEN k.result = 'FAILED' THEN 1 END) AS failed,
			 COUNT(CASE WHEN k.result = 'ABSENT' THEN 1 END) AS absent
			FROM exam_sessions x LEFT JOIN exam_candidates k ON k.session_id = x.id LEFT JOIN tuition_fee_types t ON t.id = x.fee_type_id
			""" + where + " GROUP BY x.id, x.exam_type, x.name, x.registration_deadline, x.starts_on, x.fee_type_id, t.name ORDER BY x.name", scope, (rs, row) ->
			new ExamSession(uuid(rs, "id"), ExamType.valueOf(rs.getString("exam_type")), rs.getString("name"), date(rs, "registration_deadline"),
				date(rs, "starts_on"), uuid(rs, "fee_type_id") == null ? null : new ExamSession.FeeType(uuid(rs, "fee_type_id"), rs.getString("fee_type_name")),
				documents.getOrDefault(uuid(rs, "id"), List.of()), new ExamSession.Counts(rs.getInt("candidates"),
				rs.getInt("submitted"), rs.getInt("admitted"), rs.getInt("failed"), rs.getInt("absent"))));
	}

	@Override
	public void lockSession(UUID sessionId) {
		jdbc.queryForList("SELECT id FROM exam_sessions WHERE id = :id FOR UPDATE", Map.of("id", sessionId), UUID.class);
	}

	@Override
	public boolean nameExists(UUID academicYearId, String name, UUID exceptId) {
		return count("SELECT COUNT(*) FROM exam_sessions WHERE academic_year_id = :year AND LOWER(name) = LOWER(:name) AND id <> :id",
			new MapSqlParameterSource("year", academicYearId).addValue("name", name).addValue("id", exceptId)) > 0;
	}

	@Override
	public boolean feeTypeAvailable(UUID establishmentId, UUID feeTypeId) {
		return count("SELECT COUNT(*) FROM tuition_fee_types WHERE id = :id AND establishment_id = :school AND enabled = TRUE",
			new MapSqlParameterSource("id", feeTypeId).addValue("school", establishmentId)) > 0;
	}

	@Override
	public void insertSession(UUID establishmentId, UUID academicYearId, ExamSession session, String username, Instant at) {
		jdbc.update("INSERT INTO exam_sessions (id, establishment_id, academic_year_id, exam_type, name, registration_deadline, starts_on, fee_type_id, created_by, "
			+ "updated_by, updated_at) VALUES (:id, :school, :year, :type, :name, :deadline, :starts, :feeType, :by, :by, :at)",
			parameters(session, username, at).addValue("school", establishmentId).addValue("year", academicYearId));
		saveDocuments(session);
	}

	@Override
	public void updateSession(ExamSession session, String username, Instant at) {
		jdbc.update("UPDATE exam_sessions SET exam_type = :type, name = :name, registration_deadline = :deadline, starts_on = :starts, fee_type_id = :feeType, updated_by = :by, "
			+ "updated_at = :at WHERE id = :id", parameters(session, username, at));
		saveDocuments(session);
	}

	/** Met à jour sur place : supprimer puis recréer casserait les pièces déjà cochées. */
	private void saveDocuments(ExamSession session) {
		var kept = session.documents().stream().map(ExamSession.Document::id).toList();
		jdbc.update("DELETE FROM exam_session_documents WHERE session_id = :id" + (kept.isEmpty() ? "" : " AND id NOT IN (:kept)"),
			new MapSqlParameterSource("id", session.id()).addValue("kept", kept));
		int order = 0;
		for (var document : session.documents()) {
			var values = new MapSqlParameterSource("id", document.id()).addValue("session", session.id()).addValue("label", document.label()).addValue("order", order++);
			if (jdbc.update("UPDATE exam_session_documents SET label = :label, sort_order = :order WHERE id = :id AND session_id = :session", values) == 0) {
				jdbc.update("INSERT INTO exam_session_documents (id, session_id, label, sort_order) VALUES (:id, :session, :label, :order)", values);
			}
		}
	}

	@Override
	public void deleteSession(UUID sessionId) {
		jdbc.update("DELETE FROM exam_session_documents WHERE session_id = :id", Map.of("id", sessionId));
		jdbc.update("DELETE FROM exam_sessions WHERE id = :id", Map.of("id", sessionId));
	}

	@Override
	public boolean documentReceived(Collection<UUID> documentIds) {
		return count("SELECT COUNT(*) FROM exam_candidate_documents WHERE document_id IN (:ids)", new MapSqlParameterSource("ids", documentIds)) > 0;
	}

	@Override
	public List<ExamCandidate> findCandidates(UUID academicYearId, UUID sessionId) { return candidates(academicYearId, sessionId, null); }

	@Override
	public Optional<ExamCandidate> findCandidate(UUID academicYearId, UUID sessionId, UUID studentId) {
		return candidates(academicYearId, sessionId, studentId).stream().findFirst();
	}

	@Override
	public List<UUID> findSessionIds(UUID establishmentId, UUID academicYearId, UUID studentId) {
		return jdbc.queryForList("SELECT x.id FROM exam_sessions x JOIN exam_candidates k ON k.session_id = x.id WHERE x.establishment_id = :school "
			+ "AND x.academic_year_id = :year AND k.student_id = :student ORDER BY x.starts_on NULLS LAST, x.name",
			new MapSqlParameterSource("school", establishmentId).addValue("year", academicYearId).addValue("student", studentId), UUID.class);
	}

	private List<ExamCandidate> candidates(UUID academicYearId, UUID sessionId, UUID studentId) {
		var scope = new MapSqlParameterSource("session", sessionId).addValue("year", academicYearId).addValue("student", studentId);
		String only = studentId == null ? "" : " AND k.student_id = :student";
		Map<UUID, Set<UUID>> received = new HashMap<>();
		jdbc.query("SELECT d.candidate_id, d.document_id FROM exam_candidate_documents d JOIN exam_candidates k ON k.id = d.candidate_id "
			+ "WHERE d.session_id = :session" + only, scope, rs -> {
			received.computeIfAbsent(uuid(rs, "candidate_id"), key -> new HashSet<>()).add(uuid(rs, "document_id"));
		});
		return jdbc.query("SELECT k.*, " + STUDENT + " FROM exam_candidates k JOIN students s ON s.id = k.student_id" + ENROLLMENT
			+ " WHERE k.session_id = :session" + only + " ORDER BY s.last_name, s.first_name, s.id", scope, (rs, row) -> new ExamCandidate(uuid(rs, "id"), student(rs),
				received.getOrDefault(uuid(rs, "id"), Set.of()), new ExamCandidate.Details(rs.getString("candidate_number"), rs.getString("center"),
				rs.getString("series"), date(rs, "submitted_on"), ExamResult.valueOf(rs.getString("result")), rs.getString("mention")), List.of()));
	}

	@Override
	public List<ExamCandidate.Student> findEligible(UUID establishmentId, UUID academicYearId, UUID sessionId, UUID schoolClassId) {
		return jdbc.query("SELECT " + STUDENT + " FROM students s" + ENROLLMENT + """
			 WHERE s.establishment_id = :school AND n.status = 'ACTIVE' AND n.school_class_id = :class
			 AND NOT EXISTS (SELECT 1 FROM exam_candidates k WHERE k.session_id = :session AND k.student_id = s.id)
			 ORDER BY s.last_name, s.first_name, s.id
			""", new MapSqlParameterSource("school", establishmentId).addValue("year", academicYearId).addValue("session", sessionId)
			.addValue("class", schoolClassId), (rs, row) -> student(rs));
	}

	@Override
	public Set<UUID> findEnrolled(UUID establishmentId, UUID academicYearId, Collection<UUID> studentIds) {
		return new HashSet<>(jdbc.queryForList("SELECT student_id FROM enrollments WHERE establishment_id = :school AND academic_year_id = :year "
			+ "AND status = 'ACTIVE' AND student_id IN (:ids)", new MapSqlParameterSource("school", establishmentId).addValue("year", academicYearId)
			.addValue("ids", studentIds), UUID.class));
	}

	@Override
	public Map<UUID, List<ExamCandidate.Fee>> findFees(UUID establishmentId, UUID academicYearId, UUID sessionId) {
		return fees(establishmentId, academicYearId, sessionId, null);
	}

	@Override
	public List<ExamCandidate.Fee> findStudentFees(UUID establishmentId, UUID academicYearId, UUID sessionId, UUID studentId) {
		return fees(establishmentId, academicYearId, sessionId, studentId).getOrDefault(studentId, List.of());
	}

	private Map<UUID, List<ExamCandidate.Fee>> fees(UUID establishmentId, UUID academicYearId, UUID sessionId, UUID studentId) {
		Map<UUID, List<ExamCandidate.Fee>> fees = new HashMap<>();
		jdbc.query("""
			SELECT c.student_id, c.currency, SUM(c.amount) AS billed, SUM(COALESCE(p.paid, 0)) AS paid
			FROM student_fee_charges c JOIN tuition_fee_definitions f ON f.id = c.fee_id
			 JOIN exam_candidates k ON k.student_id = c.student_id AND k.session_id = :session
			 JOIN exam_sessions x ON x.id = k.session_id
			 JOIN tuition_fee_types t ON t.id = f.fee_type_id AND (t.id = x.fee_type_id OR (x.fee_type_id IS NULL AND t.code = :code))
			 LEFT JOIN (SELECT charge_id, SUM(net_amount) AS paid FROM tuition_net_payments WHERE establishment_id = :school GROUP BY charge_id) p
			  ON p.charge_id = c.id
			WHERE c.establishment_id = :school AND c.academic_year_id = :year
			""" + (studentId == null ? "" : " AND c.student_id = :student") + " GROUP BY c.student_id, c.currency ORDER BY c.currency", new MapSqlParameterSource("school", establishmentId).addValue("year", academicYearId).addValue("session", sessionId)
			.addValue("code", DefaultTuitionFeeType.EXAM.code()).addValue("student", studentId), rs -> {
				fees.computeIfAbsent(uuid(rs, "student_id"), key -> new ArrayList<>())
					.add(new ExamCandidate.Fee(rs.getString("currency"), rs.getBigDecimal("billed"), rs.getBigDecimal("paid")));
			});
		return fees;
	}

	@Override
	public void insertCandidate(UUID sessionId, UUID studentId, String username, Instant at) {
		jdbc.update("INSERT INTO exam_candidates (id, session_id, student_id, result, updated_by, updated_at) VALUES (:id, :session, :student, 'PENDING', :by, :at)",
			new MapSqlParameterSource("id", UUID.randomUUID()).addValue("session", sessionId).addValue("student", studentId).addValue("by", username).addValue("at", utc(at)));
	}

	@Override
	public boolean candidateNumberExists(UUID sessionId, String number, UUID exceptId) {
		return count("SELECT COUNT(*) FROM exam_candidates WHERE session_id = :session AND candidate_number = :number AND id <> :id",
			new MapSqlParameterSource("session", sessionId).addValue("number", number).addValue("id", exceptId)) > 0;
	}

	@Override
	public void updateCandidate(UUID sessionId, UUID candidateId, ExamCandidate.Details details, Set<UUID> documentIds, String username, Instant at) {
		var values = new MapSqlParameterSource("id", candidateId).addValue("session", sessionId).addValue("number", details.candidateNumber())
			.addValue("center", details.center()).addValue("series", details.series()).addValue("submitted", details.submittedOn())
			.addValue("result", details.result().name()).addValue("mention", details.mention()).addValue("by", username).addValue("at", utc(at));
		jdbc.update("UPDATE exam_candidates SET candidate_number = :number, center = :center, series = :series, submitted_on = :submitted, result = :result, "
			+ "mention = :mention, updated_by = :by, updated_at = :at WHERE id = :id AND session_id = :session", values);
		jdbc.update("DELETE FROM exam_candidate_documents WHERE candidate_id = :id", values);
		documentIds.forEach(document -> jdbc.update("INSERT INTO exam_candidate_documents (candidate_id, document_id, session_id) VALUES (:id, :document, :session)",
			new MapSqlParameterSource("id", candidateId).addValue("document", document).addValue("session", sessionId)));
	}

	@Override
	public void deleteCandidate(UUID candidateId) {
		jdbc.update("DELETE FROM exam_candidate_documents WHERE candidate_id = :id", Map.of("id", candidateId));
		jdbc.update("DELETE FROM exam_candidates WHERE id = :id", Map.of("id", candidateId));
	}

	private long count(String sql, MapSqlParameterSource values) { return jdbc.queryForObject(sql, values, Long.class); }

	private static MapSqlParameterSource parameters(ExamSession session, String username, Instant at) {
		return new MapSqlParameterSource("id", session.id()).addValue("type", session.type().name()).addValue("name", session.name())
			.addValue("deadline", session.registrationDeadline()).addValue("starts", session.startsOn())
			.addValue("feeType", session.feeType() == null ? null : session.feeType().id()).addValue("by", username).addValue("at", utc(at));
	}

	private static ExamCandidate.Student student(ResultSet rs) throws SQLException {
		String series = rs.getString("class_series");
		return new ExamCandidate.Student(uuid(rs, "student_id"), rs.getString("student_number"), rs.getString("national_student_number"),
			rs.getString("first_name"), rs.getString("last_name"), rs.getString("gender"), date(rs, "date_of_birth"), rs.getString("place_of_birth"),
			series == null ? rs.getString("class_name") : rs.getString("class_name") + " " + series, rs.getString("room_name"),
			"ACTIVE".equals(rs.getString("enrollment_status")));
	}

	private static UUID uuid(ResultSet rs, String column) throws SQLException { return rs.getObject(column, UUID.class); }

	private static LocalDate date(ResultSet rs, String column) throws SQLException { return rs.getObject(column, LocalDate.class); }

	private static OffsetDateTime utc(Instant at) { return OffsetDateTime.ofInstant(at, ZoneOffset.UTC); }
}
