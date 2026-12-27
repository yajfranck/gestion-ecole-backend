package com.galactique.gestionecole.enrollments.infrastructure.persistence;

import com.galactique.gestionecole.shared.ResultPage;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.enrollments.domain.ClassroomAssignmentCandidate;
import com.galactique.gestionecole.enrollments.domain.ClassroomAssignmentCandidatePage;
import com.galactique.gestionecole.enrollments.domain.ClassroomAssignmentCandidateRepository;

@Repository
public class JdbcClassroomAssignmentCandidateRepository implements ClassroomAssignmentCandidateRepository {
	private static final String COLUMNS = """
		SELECT s.id AS student_id, s.student_number, s.first_name, s.last_name,
			e.id AS enrollment_id, e.school_class_id, cl.name AS class_name, e.classroom_id, room.name AS classroom_name
		""";
	private static final String ORDER = " ORDER BY LOWER(s.last_name), LOWER(s.first_name), s.student_number, s.id";

	private final NamedParameterJdbcTemplate jdbc;

	public JdbcClassroomAssignmentCandidateRepository(JdbcTemplate jdbc) {
		this.jdbc = new NamedParameterJdbcTemplate(jdbc);
	}

	@Override
	@Transactional(readOnly = true)
	public ClassroomAssignmentCandidatePage findClassCandidates(UUID establishmentId, UUID academicYearId,
		UUID schoolClassId, String search, boolean withoutClassroomOnly, UUID classroomId, int page, int size) {
		var parameters = new MapSqlParameterSource().addValue("school", establishmentId)
			.addValue("year", academicYearId).addValue("schoolClass", schoolClassId);
		StringBuilder from = new StringBuilder("""
			 FROM enrollments e
			JOIN students s ON s.id = e.student_id AND s.establishment_id = e.establishment_id
			JOIN school_classes cl ON cl.id = e.school_class_id AND cl.establishment_id = e.establishment_id
			LEFT JOIN classrooms room ON room.id = e.classroom_id AND room.establishment_id = e.establishment_id
				AND room.academic_year_id = e.academic_year_id
			WHERE e.establishment_id = :school AND e.academic_year_id = :year AND e.school_class_id = :schoolClass
				AND e.status = 'ACTIVE' AND s.enabled = TRUE
			""");
		if (withoutClassroomOnly) {
			from.append(" AND e.classroom_id IS NULL");
		}
		if (classroomId != null) {
			from.append(" AND e.classroom_id = :classroom");
			parameters.addValue("classroom", classroomId);
		}
		if (search != null) {
			// Les jokers saisis sont recherchés littéralement, comme dans la recherche des élèves.
			parameters.addValue("pattern", ResultPage.pattern(search));
			from.append("""
				 AND (""" + ResultPage.FOLD + "s.first_name || ' ' || s.last_name" + ResultPage.UNFOLD + """
					 LIKE :pattern ESCAPE '!'
					OR """ + ResultPage.FOLD + "s.last_name || ' ' || s.first_name" + ResultPage.UNFOLD + """
					 LIKE :pattern ESCAPE '!'
					OR LOWER(s.student_number) LIKE :pattern ESCAPE '!')
				""");
		}
		Long total = jdbc.queryForObject("SELECT COUNT(*)" + from, parameters, Long.class);
		parameters.addValue("limit", size).addValue("offset", (long) page * size);
		List<ClassroomAssignmentCandidate> content = jdbc.query(
			COLUMNS + from + ORDER + " LIMIT :limit OFFSET :offset", parameters, this::map);
		return new ClassroomAssignmentCandidatePage(content, page, size, total == null ? 0 : total);
	}

	@Override
	@Transactional(readOnly = true)
	public List<ClassroomAssignmentCandidate> findStudents(UUID establishmentId, UUID academicYearId,
		List<UUID> studentIds) {
		if (studentIds.isEmpty()) {
			return List.of();
		}
		var parameters = new MapSqlParameterSource().addValue("school", establishmentId)
			.addValue("year", academicYearId).addValue("students", studentIds);
		return jdbc.query(COLUMNS + """
			 FROM students s
			LEFT JOIN enrollments e ON e.student_id = s.id AND e.establishment_id = s.establishment_id
				AND e.academic_year_id = :year AND e.status = 'ACTIVE'
			LEFT JOIN school_classes cl ON cl.id = e.school_class_id AND cl.establishment_id = s.establishment_id
			LEFT JOIN classrooms room ON room.id = e.classroom_id AND room.establishment_id = s.establishment_id
				AND room.academic_year_id = :year
			WHERE s.establishment_id = :school AND s.enabled = TRUE AND s.id IN (:students)
			""" + ORDER, parameters, this::map);
	}

	private ClassroomAssignmentCandidate map(ResultSet rs, int row) throws SQLException {
		return new ClassroomAssignmentCandidate(rs.getObject("student_id", UUID.class), rs.getString("student_number"),
			rs.getString("first_name"), rs.getString("last_name"), rs.getObject("enrollment_id", UUID.class),
			rs.getObject("school_class_id", UUID.class), rs.getString("class_name"),
			rs.getObject("classroom_id", UUID.class), rs.getString("classroom_name"));
	}
}
