package com.galactique.gestionecole.studentimports.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.studentimports.domain.StudentImport;
import com.galactique.gestionecole.studentimports.domain.StudentImportError;
import com.galactique.gestionecole.studentimports.domain.StudentImportFailure;
import com.galactique.gestionecole.studentimports.domain.StudentImportRepository;
import com.galactique.gestionecole.studentimports.domain.StudentImportStatus;

@Repository
public class JdbcStudentImportRepository implements StudentImportRepository {
	private final JdbcTemplate jdbc;

	public JdbcStudentImportRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	@Transactional
	public StudentImport create(UUID establishmentId, UUID academicYearId, int totalRows, String requestedBy,
		Instant createdAt) {
		UUID id = UUID.randomUUID();
		jdbc.update("""
			INSERT INTO student_imports(id, establishment_id, academic_year_id, status, total_rows, requested_by, created_at)
			VALUES(?, ?, ?, 'PENDING', ?, ?, ?)
			""", id, establishmentId, academicYearId, totalRows, requestedBy, Timestamp.from(createdAt));
		return find(establishmentId, academicYearId, id).orElseThrow();
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<StudentImport> find(UUID establishmentId, UUID academicYearId, UUID importId) {
		List<StudentImportError> errors = jdbc.query(
			"SELECT * FROM student_import_errors WHERE import_id = ? ORDER BY position",
			(row, index) -> new StudentImportError(row.getInt("line_number"), row.getString("column_name"),
				StudentImportError.Code.valueOf(row.getString("code")), row.getString("message")), importId);
		return jdbc.query("SELECT * FROM student_imports WHERE id = ? AND establishment_id = ? AND academic_year_id = ?",
			(row, index) -> toDomain(row, errors), importId, establishmentId, academicYearId).stream().findFirst();
	}

	@Override
	@Transactional
	public void markProcessing(UUID importId, Instant at) {
		jdbc.update("UPDATE student_imports SET status = 'PROCESSING', started_at = ? WHERE id = ?",
			Timestamp.from(at), importId);
	}

	@Override
	@Transactional
	public void markCompleted(UUID importId, int importedCount, int withoutClassroomCount, int invitationCount,
		Instant at) {
		jdbc.update("""
			UPDATE student_imports SET status = 'COMPLETED', imported_count = ?, without_classroom_count = ?,
				invitation_count = ?, finished_at = ?
			WHERE id = ?
			""", importedCount, withoutClassroomCount, invitationCount, Timestamp.from(at), importId);
	}

	@Override
	@Transactional
	public void markFailed(UUID importId, StudentImportFailure failure, List<StudentImportError> errors, Instant at) {
		jdbc.update("UPDATE student_imports SET status = 'FAILED', failure_code = ?, finished_at = ? WHERE id = ?",
			failure.name(), Timestamp.from(at), importId);
		List<Object[]> rows = new ArrayList<>();
		for (StudentImportError error : errors) {
			rows.add(new Object[] {importId, rows.size(), error.line(), error.column(), error.code().name(), error.message()});
		}
		jdbc.batchUpdate("""
			INSERT INTO student_import_errors(import_id, position, line_number, column_name, code, message)
			VALUES(?, ?, ?, ?, ?, ?)
			""", rows);
	}

	@Override
	@Transactional
	public void recordFailedInvitations(UUID importId, int count) {
		jdbc.update("UPDATE student_imports SET failed_invitation_count = ? WHERE id = ?", count, importId);
	}

	@Override
	@Transactional
	public int failUnfinished(Instant at) {
		return jdbc.update("""
			UPDATE student_imports SET status = 'FAILED', failure_code = 'INTERRUPTED', finished_at = ?
			WHERE status IN ('PENDING', 'PROCESSING')
			""", Timestamp.from(at));
	}

	private static StudentImport toDomain(ResultSet row, List<StudentImportError> errors) throws SQLException {
		String failure = row.getString("failure_code");
		return new StudentImport(row.getObject("id", UUID.class), row.getObject("establishment_id", UUID.class),
			row.getObject("academic_year_id", UUID.class), StudentImportStatus.valueOf(row.getString("status")),
			row.getInt("total_rows"), row.getInt("imported_count"),
			row.getInt("without_classroom_count"), row.getInt("invitation_count"),
			row.getInt("failed_invitation_count"), failure == null ? null : StudentImportFailure.valueOf(failure),
			row.getString("requested_by"), instant(row, "created_at"), instant(row, "started_at"),
			instant(row, "finished_at"), errors);
	}

	private static Instant instant(ResultSet row, String column) throws SQLException {
		Timestamp value = row.getTimestamp(column);
		return value == null ? null : value.toInstant();
	}
}
