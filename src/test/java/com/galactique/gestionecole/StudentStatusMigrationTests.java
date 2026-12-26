package com.galactique.gestionecole;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class StudentStatusMigrationTests {
	@Test
	void existingRecordsReceiveTheStatusTheirDataProves() {
		var source = new DriverManagerDataSource("jdbc:h2:mem:student_status_migration_" + UUID.randomUUID()
			+ ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
		Flyway.configure().dataSource(source).locations("classpath:db/migration").target("34").load().migrate();
		var jdbc = new JdbcTemplate(source);
		UUID school = UUID.randomUUID();
		UUID year = UUID.randomUUID();
		UUID schoolClass = UUID.randomUUID();
		jdbc.update("INSERT INTO establishments (id, code, name, created_at, updated_at) VALUES (?, 'S', 'School', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)", school);
		jdbc.update("INSERT INTO academic_years (id, establishment_id, name, starts_on, ends_on, created_at, updated_at) VALUES (?, ?, 'Y', DATE '2025-09-01', DATE '2026-06-30', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)", year, school);
		jdbc.update("INSERT INTO school_classes (id, establishment_id, code, name, created_at, updated_at) VALUES (?, ?, '6', 'Sixième', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)", schoolClass, school);
		UUID enrolled = student(jdbc, school, "1", true);
		UUID cancelled = student(jdbc, school, "2", true);
		UUID idle = student(jdbc, school, "3", true);
		UUID archived = student(jdbc, school, "4", false);
		enroll(jdbc, school, year, schoolClass, enrolled);
		enroll(jdbc, school, year, schoolClass, cancelled);
		enroll(jdbc, school, year, schoolClass, archived);
		jdbc.update("UPDATE enrollments SET status = 'CANCELLED', cancelled_at = CURRENT_TIMESTAMP, cancelled_by = 'x', cancellation_reason = 'x' WHERE student_id = ?", cancelled);

		Flyway.configure().dataSource(source).locations("classpath:db/migration").target("35").load().migrate();

		assertEquals("ACTIVE", status(jdbc, enrolled));
		assertEquals("PRE_REGISTERED", status(jdbc, cancelled));
		assertEquals("PRE_REGISTERED", status(jdbc, idle));
		assertEquals("ARCHIVED", status(jdbc, archived));
		assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM student_status_history", Integer.class));
		assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("UPDATE students SET enabled = FALSE WHERE id = ?", idle));
	}

	private static UUID student(JdbcTemplate jdbc, UUID school, String number, boolean enabled) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO students (id, establishment_id, student_number, first_name, last_name, enabled, created_at, updated_at) VALUES (?, ?, ?, 'A', 'B', ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)", id, school, number, enabled);
		return id;
	}

	private static void enroll(JdbcTemplate jdbc, UUID school, UUID year, UUID schoolClass, UUID student) {
		jdbc.update("INSERT INTO enrollments (id, establishment_id, student_id, academic_year_id, school_class_id, created_at) VALUES (?, ?, ?, ?, ?, CURRENT_TIMESTAMP)", UUID.randomUUID(), school, student, year, schoolClass);
	}

	private static String status(JdbcTemplate jdbc, UUID student) {
		return jdbc.queryForObject("SELECT status FROM students WHERE id = ?", String.class, student);
	}
}
