package com.galactique.gestionecole.attendance.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.galactique.gestionecole.attendance.domain.AbsenceJustification;
import com.galactique.gestionecole.attendance.domain.AbsenceJustificationRepository;
import com.galactique.gestionecole.attendance.domain.AbsenceJustificationStatus;
import com.galactique.gestionecole.shared.ResultPage;

@Repository
public class JdbcAbsenceJustificationRepository implements AbsenceJustificationRepository {
	private static final String SELECT = """
		SELECT j.*, s.first_name, s.last_name FROM absence_justifications j JOIN students s ON s.id = j.student_id
		WHERE j.establishment_id = :school AND j.academic_year_id = :year""";

	private final NamedParameterJdbcTemplate jdbc;

	public JdbcAbsenceJustificationRepository(NamedParameterJdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public void lockStudent(UUID studentId) {
		jdbc.queryForList("SELECT id FROM students WHERE id = :id FOR UPDATE", new MapSqlParameterSource("id", studentId));
	}

	@Override
	public boolean overlaps(UUID studentId, UUID academicYearId, LocalDate from, LocalDate to) {
		return jdbc.queryForObject("""
			SELECT COUNT(*) FROM absence_justifications WHERE student_id = :student AND academic_year_id = :year
			AND status IN ('PENDING', 'ACCEPTED') AND starts_on <= :to AND ends_on >= :from
			""", new MapSqlParameterSource("student", studentId).addValue("year", academicYearId)
				.addValue("from", from).addValue("to", to), Long.class) > 0;
	}

	@Override
	public void save(AbsenceJustification item) {
		var document = item.document();
		jdbc.update("""
			INSERT INTO absence_justifications (id, establishment_id, academic_year_id, student_id, starts_on, ends_on, reason, status,
			 file_name, media_type, file_size, storage_key, submitted_by, submitted_at)
			VALUES (:id, :school, :year, :student, :from, :to, :reason, :status, :file, :type, :size, :key, :by, :at)
			""", scope(item.establishmentId(), item.academicYearId()).addValue("id", item.id()).addValue("student", item.studentId())
				.addValue("from", item.startsOn()).addValue("to", item.endsOn()).addValue("reason", item.reason())
				.addValue("status", item.status().name()).addValue("file", document == null ? null : document.fileName())
				.addValue("type", document == null ? null : document.mediaType())
				.addValue("size", document == null ? null : document.size())
				.addValue("key", document == null ? null : document.storageKey())
				.addValue("by", item.submittedBy()).addValue("at", utc(item.submittedAt())));
	}

	@Override
	public Optional<AbsenceJustification> find(UUID establishmentId, UUID academicYearId, UUID id) {
		return jdbc.query(SELECT + " AND j.id = :id", scope(establishmentId, academicYearId).addValue("id", id), this::map)
			.stream().findFirst();
	}

	@Override
	public Optional<AbsenceJustification> findForUpdate(UUID establishmentId, UUID academicYearId, UUID id) {
		jdbc.queryForList("SELECT id FROM absence_justifications WHERE id = :id FOR UPDATE", new MapSqlParameterSource("id", id));
		return find(establishmentId, academicYearId, id);
	}

	@Override
	public List<AbsenceJustification> findByStudent(UUID establishmentId, UUID academicYearId, UUID studentId) {
		return jdbc.query(SELECT + " AND j.student_id = :student ORDER BY j.submitted_at DESC, j.id",
			scope(establishmentId, academicYearId).addValue("student", studentId), this::map);
	}

	@Override
	public ResultPage<AbsenceJustification> findPage(UUID establishmentId, UUID academicYearId, AbsenceJustificationStatus status,
		int page, int size) {
		String filter = status == null ? "" : " AND j.status = :status";
		var parameters = scope(establishmentId, academicYearId).addValue("status", status == null ? null : status.name())
			.addValue("size", size).addValue("offset", (long) page * size);
		var content = jdbc.query(SELECT + filter
			+ " ORDER BY CASE WHEN j.status = 'PENDING' THEN 0 ELSE 1 END, j.submitted_at DESC, j.id LIMIT :size OFFSET :offset",
			parameters, this::map);
		return new ResultPage<>(content, page, size, jdbc.queryForObject("SELECT COUNT(*) FROM absence_justifications j "
			+ "WHERE j.establishment_id = :school AND j.academic_year_id = :year" + filter, parameters, Long.class));
	}

	@Override
	public void review(UUID id, AbsenceJustificationStatus status, String comment, String username, Instant at) {
		jdbc.update("""
			UPDATE absence_justifications SET status = :status, review_comment = :comment, reviewed_by = :by, reviewed_at = :at
			WHERE id = :id
			""", new MapSqlParameterSource("id", id).addValue("status", status.name()).addValue("comment", comment)
				.addValue("by", username).addValue("at", utc(at)));
	}

	@Override
	public void delete(UUID id) {
		jdbc.update("DELETE FROM absence_justifications WHERE id = :id", new MapSqlParameterSource("id", id));
	}

	@Override
	public int justifyRecordedAbsences(AbsenceJustification item, String username, Instant at) {
		return jdbc.update("""
			UPDATE attendance_records SET absence_justified = TRUE, updated_by = :by, updated_at = :at
			WHERE status = 'ABSENT' AND absence_justified = FALSE AND attendance_date BETWEEN :from AND :to
			AND enrollment_id IN (SELECT e.id FROM enrollments e WHERE e.establishment_id = :school
			 AND e.academic_year_id = :year AND e.student_id = :student)
			""", scope(item.establishmentId(), item.academicYearId()).addValue("student", item.studentId())
				.addValue("from", item.startsOn()).addValue("to", item.endsOn()).addValue("by", username).addValue("at", utc(at)));
	}

	@Override
	public Set<UUID> findCoveredEnrollments(Collection<UUID> enrollmentIds, LocalDate date) {
		if (enrollmentIds.isEmpty()) {
			return Set.of();
		}
		return Set.copyOf(jdbc.queryForList("""
			SELECT DISTINCT e.id FROM enrollments e JOIN absence_justifications j ON j.student_id = e.student_id
			 AND j.academic_year_id = e.academic_year_id
			WHERE e.id IN (:ids) AND j.status = 'ACCEPTED' AND j.starts_on <= :date AND j.ends_on >= :date
			""", new MapSqlParameterSource("ids", enrollmentIds).addValue("date", date), UUID.class));
	}

	private AbsenceJustification map(ResultSet rs, int row) throws SQLException {
		String key = rs.getString("storage_key");
		return new AbsenceJustification(rs.getObject("id", UUID.class), rs.getObject("establishment_id", UUID.class),
			rs.getObject("academic_year_id", UUID.class), rs.getObject("student_id", UUID.class),
			rs.getString("last_name") + " " + rs.getString("first_name"),
			rs.getObject("starts_on", LocalDate.class), rs.getObject("ends_on", LocalDate.class), rs.getString("reason"),
			AbsenceJustificationStatus.valueOf(rs.getString("status")),
			key == null ? null : new AbsenceJustification.Document(rs.getString("file_name"), rs.getString("media_type"),
				rs.getLong("file_size"), key),
			rs.getString("submitted_by"), instant(rs, "submitted_at"), rs.getString("reviewed_by"), instant(rs, "reviewed_at"),
			rs.getString("review_comment"));
	}

	private static Instant instant(ResultSet rs, String column) throws SQLException {
		var value = rs.getObject(column, OffsetDateTime.class);
		return value == null ? null : value.toInstant();
	}

	private static OffsetDateTime utc(Instant at) { return at.atOffset(ZoneOffset.UTC); }

	private static MapSqlParameterSource scope(UUID establishmentId, UUID academicYearId) {
		return new MapSqlParameterSource("school", establishmentId).addValue("year", academicYearId);
	}
}
