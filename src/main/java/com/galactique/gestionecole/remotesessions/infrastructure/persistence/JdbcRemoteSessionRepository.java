package com.galactique.gestionecole.remotesessions.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.galactique.gestionecole.remotesessions.domain.ChildRemoteSession;
import com.galactique.gestionecole.remotesessions.domain.ParticipationStatus;
import com.galactique.gestionecole.remotesessions.domain.RemoteSession;
import com.galactique.gestionecole.remotesessions.domain.RemoteSessionPage;
import com.galactique.gestionecole.remotesessions.domain.RemoteSessionRepository;
import com.galactique.gestionecole.remotesessions.domain.RemoteSessionStatus;
import com.galactique.gestionecole.remotesessions.domain.StudentParticipation;

@Repository
public class JdbcRemoteSessionRepository implements RemoteSessionRepository {
	private static final String COLUMNS = """
		SELECT r.*, c.name AS class_name, u.name AS subject_name, t.first_name AS teacher_first, t.last_name AS teacher_last
		""";
	private static final String TABLES = """
		FROM remote_sessions r JOIN school_classes c ON c.id = r.school_class_id JOIN subjects u ON u.id = r.subject_id
		JOIN employees t ON t.id = r.teacher_id
		""";

	private final NamedParameterJdbcTemplate jdbc;

	public JdbcRemoteSessionRepository(NamedParameterJdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public void insert(RemoteSession session) {
		jdbc.update("""
			INSERT INTO remote_sessions (id, establishment_id, academic_year_id, school_class_id, subject_id, teacher_id, title,
				instructions, starts_at, ends_at, duration_minutes, meeting_url, replay_url, status, notify_guardians,
				created_by, updated_by, created_at, updated_at)
			VALUES (:id, :school, :year, :class, :subject, :teacher, :title, :instructions, :starts, :ends, :duration, :meeting,
				:replay, :status, :notify, :creator, :creator, :created, :updated)
			""", parameters(session).addValue("school", session.establishmentId()).addValue("year", session.academicYearId())
			.addValue("class", session.schoolClassId()).addValue("creator", session.createdBy())
			.addValue("created", utc(session.createdAt())));
	}

	@Override
	public void update(RemoteSession session, String actor) {
		jdbc.update("""
			UPDATE remote_sessions SET subject_id = :subject, teacher_id = :teacher, title = :title, instructions = :instructions,
				starts_at = :starts, ends_at = :ends, duration_minutes = :duration, meeting_url = :meeting, replay_url = :replay,
				status = :status, notify_guardians = :notify, updated_by = :actor, updated_at = :updated
			WHERE id = :id
			""", parameters(session).addValue("actor", actor));
	}

	private static MapSqlParameterSource parameters(RemoteSession s) {
		return new MapSqlParameterSource("id", s.id()).addValue("subject", s.subjectId()).addValue("teacher", s.teacherId())
			.addValue("title", s.title()).addValue("instructions", s.instructions()).addValue("starts", utc(s.startsAt()))
			.addValue("ends", utc(s.endsAt())).addValue("duration", s.durationMinutes()).addValue("meeting", s.meetingUrl())
			.addValue("replay", s.replayUrl()).addValue("status", s.status().name()).addValue("notify", s.notifyGuardians())
			.addValue("updated", utc(s.updatedAt()));
	}

	@Override
	public Optional<RemoteSession> find(UUID establishmentId, UUID academicYearId, UUID sessionId) {
		return jdbc.query(COLUMNS + TABLES + "WHERE r.id = :id AND r.establishment_id = :school AND r.academic_year_id = :year",
			scope(establishmentId, academicYearId).addValue("id", sessionId), (rs, row) -> session(rs)).stream().findFirst();
	}

	@Override
	public Optional<RemoteSession> findForUpdate(UUID establishmentId, UUID academicYearId, UUID sessionId) {
		jdbc.queryForList("SELECT id FROM remote_sessions WHERE id = :id AND establishment_id = :school FOR UPDATE",
			Map.of("id", sessionId, "school", establishmentId), UUID.class);
		return find(establishmentId, academicYearId, sessionId);
	}

	@Override
	public RemoteSessionPage<RemoteSession> findPage(UUID establishmentId, UUID academicYearId, UUID schoolClassId,
		Instant from, Instant until, int page, int size) {
		var parameters = scope(establishmentId, academicYearId).addValue("size", size).addValue("offset", (long) page * size);
		String where = where(parameters, schoolClassId, from, until);
		return new RemoteSessionPage<>(jdbc.query(COLUMNS + TABLES + where + order(from, until), parameters,
			(rs, row) -> session(rs)), page, size, count("SELECT COUNT(*) FROM remote_sessions r " + where, parameters));
	}

	@Override
	public RemoteSessionPage<ChildRemoteSession> findPageForStudent(UUID establishmentId, UUID academicYearId,
		UUID schoolClassId, UUID studentId, Instant from, Instant until, int page, int size) {
		var parameters = scope(establishmentId, academicYearId).addValue("student", studentId).addValue("size", size)
			.addValue("offset", (long) page * size);
		String where = where(parameters, schoolClassId, from, until);
		return new RemoteSessionPage<>(jdbc.query(COLUMNS + ", p.status AS participation_status " + TABLES
			+ "LEFT JOIN remote_session_participations p ON p.session_id = r.id AND p.student_id = :student " + where
			+ order(from, until), parameters,
			(rs, row) -> new ChildRemoteSession(session(rs), participation(rs, "participation_status"))),
			page, size, count("SELECT COUNT(*) FROM remote_sessions r " + where, parameters));
	}

	private static String where(MapSqlParameterSource parameters, UUID schoolClassId, Instant from, Instant until) {
		StringBuilder where = new StringBuilder("WHERE r.establishment_id = :school AND r.academic_year_id = :year");
		if (schoolClassId != null) {
			where.append(" AND r.school_class_id = :class");
			parameters.addValue("class", schoolClassId);
		}
		if (from != null) {
			where.append(" AND r.starts_at >= :from");
			parameters.addValue("from", utc(from));
		}
		if (until != null) {
			where.append(" AND r.starts_at < :until");
			parameters.addValue("until", utc(until));
		}
		return where.toString();
	}

	/** Une liste « à venir » commence par la séance la plus proche, un historique par la plus récente. */
	private static String order(Instant from, Instant until) {
		return " ORDER BY r.starts_at " + (from != null && until == null ? "ASC" : "DESC") + ", r.id LIMIT :size OFFSET :offset";
	}

	@Override
	public boolean classExists(UUID establishmentId, UUID schoolClassId) {
		return count("SELECT COUNT(*) FROM school_classes WHERE id = :id AND establishment_id = :school AND enabled = TRUE",
			new MapSqlParameterSource("id", schoolClassId).addValue("school", establishmentId)) > 0;
	}

	@Override
	public boolean subjectAssigned(UUID establishmentId, UUID schoolClassId, UUID subjectId) {
		return count("""
			SELECT COUNT(*) FROM school_class_subjects a JOIN subjects u ON u.id = a.subject_id AND u.enabled = TRUE
			WHERE a.school_class_id = :class AND a.subject_id = :subject AND a.establishment_id = :school AND a.enabled = TRUE
			""", new MapSqlParameterSource("class", schoolClassId).addValue("subject", subjectId)
			.addValue("school", establishmentId)) > 0;
	}

	@Override
	public boolean teacherActive(UUID establishmentId, UUID teacherId) {
		return count("SELECT COUNT(*) FROM employees WHERE id = :id AND establishment_id = :school AND enabled = TRUE",
			new MapSqlParameterSource("id", teacherId).addValue("school", establishmentId)) > 0;
	}

	@Override
	public void lockResources(UUID schoolClassId, UUID teacherId) {
		jdbc.queryForList("SELECT id FROM school_classes WHERE id = :id FOR UPDATE", Map.of("id", schoolClassId), UUID.class);
		jdbc.queryForList("SELECT id FROM employees WHERE id = :id FOR UPDATE", Map.of("id", teacherId), UUID.class);
	}

	@Override
	public boolean overlaps(UUID establishmentId, UUID schoolClassId, UUID teacherId, Instant startsAt, Instant endsAt,
		UUID exceptSessionId) {
		return count("""
			SELECT COUNT(*) FROM remote_sessions
			WHERE establishment_id = :school AND status = 'SCHEDULED' AND id <> :id AND starts_at < :ends AND ends_at > :starts
				AND (school_class_id = :class OR teacher_id = :teacher)
			""", new MapSqlParameterSource("school", establishmentId).addValue("id", exceptSessionId)
			.addValue("class", schoolClassId).addValue("teacher", teacherId).addValue("starts", utc(startsAt))
			.addValue("ends", utc(endsAt))) > 0;
	}

	@Override
	public List<StudentParticipation> findParticipation(RemoteSession session) {
		return jdbc.query("""
			SELECT s.id, s.student_number, s.first_name, s.last_name, p.status FROM students s
			LEFT JOIN remote_session_participations p ON p.student_id = s.id AND p.session_id = :id
			WHERE s.establishment_id = :school AND (p.status IS NOT NULL OR EXISTS (
				SELECT 1 FROM enrollments n WHERE n.student_id = s.id AND n.school_class_id = :class
					AND n.academic_year_id = :year AND n.status = 'ACTIVE'))
			ORDER BY s.last_name, s.first_name, s.student_number
			""", roster(session), (rs, row) -> new StudentParticipation(uuid(rs, "id"), rs.getString("student_number"),
				rs.getString("first_name") + " " + rs.getString("last_name"), participation(rs, "status")));
	}

	@Override
	public int countEnrolled(RemoteSession session, Collection<UUID> studentIds) {
		return (int) count("""
			SELECT COUNT(DISTINCT student_id) FROM enrollments
			WHERE establishment_id = :school AND academic_year_id = :year AND school_class_id = :class AND status = 'ACTIVE'
				AND student_id IN (:students)
			""", roster(session).addValue("students", studentIds));
	}

	@Override
	public void saveParticipation(RemoteSession session, Map<UUID, ParticipationStatus> entries, String actor, Instant at) {
		entries.forEach((studentId, status) -> {
			var parameters = new MapSqlParameterSource("id", session.id()).addValue("school", session.establishmentId())
				.addValue("student", studentId).addValue("status", status.name()).addValue("actor", actor).addValue("at", utc(at));
			int updated = jdbc.update("""
				UPDATE remote_session_participations SET status = :status, recorded_by = :actor, recorded_at = :at
				WHERE session_id = :id AND student_id = :student
				""", parameters);
			if (updated == 0) {
				jdbc.update("""
					INSERT INTO remote_session_participations (session_id, establishment_id, student_id, status, recorded_by, recorded_at)
					VALUES (:id, :school, :student, :status, :actor, :at)
					""", parameters);
			}
		});
	}

	private static MapSqlParameterSource roster(RemoteSession session) {
		return scope(session.establishmentId(), session.academicYearId()).addValue("id", session.id())
			.addValue("class", session.schoolClassId());
	}

	private static MapSqlParameterSource scope(UUID establishmentId, UUID academicYearId) {
		return new MapSqlParameterSource("school", establishmentId).addValue("year", academicYearId);
	}

	private long count(String sql, MapSqlParameterSource parameters) {
		Long value = jdbc.queryForObject(sql, parameters, Long.class);
		return value == null ? 0 : value;
	}

	private static RemoteSession session(ResultSet rs) throws SQLException {
		return new RemoteSession(uuid(rs, "id"), uuid(rs, "establishment_id"), uuid(rs, "academic_year_id"),
			uuid(rs, "school_class_id"), rs.getString("class_name"), uuid(rs, "subject_id"), rs.getString("subject_name"),
			uuid(rs, "teacher_id"), rs.getString("teacher_first") + " " + rs.getString("teacher_last"), rs.getString("title"),
			rs.getString("instructions"), instant(rs, "starts_at"), rs.getInt("duration_minutes"), rs.getString("meeting_url"),
			rs.getString("replay_url"), RemoteSessionStatus.valueOf(rs.getString("status")), rs.getBoolean("notify_guardians"),
			rs.getString("created_by"), instant(rs, "created_at"), instant(rs, "updated_at"));
	}

	private static ParticipationStatus participation(ResultSet rs, String column) throws SQLException {
		String value = rs.getString(column);
		return value == null ? null : ParticipationStatus.valueOf(value);
	}

	private static UUID uuid(ResultSet rs, String column) throws SQLException {
		return rs.getObject(column, UUID.class);
	}

	private static Instant instant(ResultSet rs, String column) throws SQLException {
		return rs.getObject(column, OffsetDateTime.class).toInstant();
	}

	private static OffsetDateTime utc(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}
}
