package com.galactique.gestionecole.students.infrastructure.persistence;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.galactique.gestionecole.students.domain.StudentStatus;
import com.galactique.gestionecole.students.domain.StudentStatusChange;
import com.galactique.gestionecole.students.domain.StudentStatusHistoryRepository;

@Repository
public class JdbcStudentStatusHistoryRepository implements StudentStatusHistoryRepository {
	private final JdbcTemplate jdbc;

	public JdbcStudentStatusHistoryRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public void add(StudentStatusChange change) {
		jdbc.update("""
			INSERT INTO student_status_history (id, establishment_id, student_id, from_status, to_status, reason,
				effective_date, destination_school, changed_by, changed_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
			""", change.id(), change.establishmentId(), change.studentId(),
			change.fromStatus() == null ? null : change.fromStatus().name(), change.toStatus().name(), change.reason(),
			change.effectiveDate(), change.destinationSchool(), change.changedBy(), Timestamp.from(change.changedAt()));
	}

	@Override
	public List<StudentStatusChange> findAll(UUID establishmentId, UUID studentId) {
		return jdbc.query("""
			SELECT * FROM student_status_history WHERE establishment_id = ? AND student_id = ? ORDER BY entry_order DESC
			""", (rs, row) -> {
				String from = rs.getString("from_status");
				return new StudentStatusChange(rs.getObject("id", UUID.class), establishmentId, studentId,
					from == null ? null : StudentStatus.valueOf(from), StudentStatus.valueOf(rs.getString("to_status")),
					rs.getString("reason"), rs.getObject("effective_date", LocalDate.class),
					rs.getString("destination_school"), rs.getString("changed_by"),
					rs.getTimestamp("changed_at").toInstant());
			}, establishmentId, studentId);
	}
}
