package com.galactique.gestionecole.campuses.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.galactique.gestionecole.campuses.domain.Campus;
import com.galactique.gestionecole.campuses.domain.CampusRepository;
import com.galactique.gestionecole.campuses.domain.CampusSummary;

@Repository
public class JdbcCampusRepository implements CampusRepository {
	private final JdbcTemplate jdbc;

	public JdbcCampusRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public void insert(Campus campus) {
		jdbc.update("""
			INSERT INTO campuses (id, establishment_id, code, name, address, city, phone, enabled, created_at, updated_at)
			VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
			""", campus.id(), campus.establishmentId(), campus.code(), campus.name(), campus.address(), campus.city(),
			campus.phone(), campus.enabled(), Timestamp.from(campus.createdAt()), Timestamp.from(campus.updatedAt()));
	}

	@Override
	public void update(Campus campus) {
		jdbc.update("""
			UPDATE campuses SET code = ?, name = ?, address = ?, city = ?, phone = ?, enabled = ?, updated_at = ?
			WHERE id = ? AND establishment_id = ?
			""", campus.code(), campus.name(), campus.address(), campus.city(), campus.phone(), campus.enabled(),
			Timestamp.from(campus.updatedAt()), campus.id(), campus.establishmentId());
	}

	@Override
	public List<Campus> findAll(UUID establishmentId, boolean includeArchived) {
		return jdbc.query("SELECT * FROM campuses WHERE establishment_id = ?"
			+ (includeArchived ? "" : " AND enabled = TRUE") + " ORDER BY enabled DESC, name, id", this::map, establishmentId);
	}

	@Override
	public Optional<Campus> findForUpdate(UUID establishmentId, UUID campusId) {
		return jdbc.query("SELECT * FROM campuses WHERE id = ? AND establishment_id = ? FOR UPDATE", this::map,
			campusId, establishmentId).stream().findFirst();
	}

	@Override
	public boolean codeExists(UUID establishmentId, String code, UUID exceptId) {
		return jdbc.queryForList("SELECT id FROM campuses WHERE establishment_id = ? AND code = ?", UUID.class,
			establishmentId, code).stream().anyMatch(id -> !id.equals(exceptId));
	}

	@Override
	public boolean isUsedInOpenYear(UUID establishmentId, UUID campusId, LocalDate today) {
		return count("""
			SELECT COUNT(*) FROM classrooms c JOIN academic_years y ON y.id = c.academic_year_id
			WHERE c.campus_id = ? AND c.establishment_id = ? AND c.enabled = TRUE
				AND y.enabled = TRUE AND y.ends_on >= ?
			""", campusId, establishmentId, today) > 0;
	}

	@Override
	public boolean academicYearExists(UUID establishmentId, UUID academicYearId) {
		return count("SELECT COUNT(*) FROM academic_years WHERE id = ? AND establishment_id = ? AND enabled = TRUE",
			academicYearId, establishmentId) > 0;
	}

	@Override
	public List<CampusSummary> summarize(UUID establishmentId, UUID academicYearId) {
		// La ligne sans campus regroupe les salles non rattachées et les inscriptions encore sans salle.
		return jdbc.query("""
			SELECT p.id AS campus_id, p.name AS campus_name, COALESCE(r.classroom_count, 0) AS classroom_count,
				r.capacity, COALESCE(n.enrolled_count, 0) AS enrolled_count
			FROM (SELECT id, name, enabled FROM campuses WHERE establishment_id = ?
				UNION ALL SELECT CAST(NULL AS UUID), CAST(NULL AS VARCHAR(100)), FALSE) p
			LEFT JOIN (SELECT campus_id, COUNT(*) AS classroom_count, SUM(max_students) AS capacity FROM classrooms
				WHERE establishment_id = ? AND academic_year_id = ? AND enabled = TRUE GROUP BY campus_id) r
				ON r.campus_id = p.id OR (r.campus_id IS NULL AND p.id IS NULL)
			LEFT JOIN (SELECT c.campus_id, COUNT(*) AS enrolled_count FROM enrollments e
				LEFT JOIN classrooms c ON c.id = e.classroom_id
				WHERE e.establishment_id = ? AND e.academic_year_id = ? AND e.status = 'ACTIVE' GROUP BY c.campus_id) n
				ON n.campus_id = p.id OR (n.campus_id IS NULL AND p.id IS NULL)
			WHERE p.enabled = TRUE OR r.classroom_count > 0 OR n.enrolled_count > 0
			ORDER BY CASE WHEN p.id IS NULL THEN 1 ELSE 0 END, p.name, p.id
			""", (rs, row) -> {
				Number capacity = (Number) rs.getObject("capacity");
				return new CampusSummary(rs.getObject("campus_id", UUID.class), rs.getString("campus_name"),
					rs.getLong("classroom_count"), capacity == null ? null : capacity.longValue(), rs.getLong("enrolled_count"));
			}, establishmentId, establishmentId, academicYearId, establishmentId, academicYearId);
	}

	private long count(String sql, Object... arguments) {
		Long count = jdbc.queryForObject(sql, Long.class, arguments);
		return count == null ? 0 : count;
	}

	private Campus map(ResultSet rs, int row) throws SQLException {
		return new Campus(rs.getObject("id", UUID.class), rs.getObject("establishment_id", UUID.class),
			rs.getString("code"), rs.getString("name"), rs.getString("address"), rs.getString("city"),
			rs.getString("phone"), rs.getBoolean("enabled"), rs.getTimestamp("created_at").toInstant(),
			rs.getTimestamp("updated_at").toInstant());
	}
}
