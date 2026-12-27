package com.galactique.gestionecole.modules.infrastructure.persistence;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.galactique.gestionecole.modules.domain.SchoolModule;
import com.galactique.gestionecole.modules.domain.SchoolModuleRepository;
import com.galactique.gestionecole.shared.ResultPage;

@Repository
public class JdbcSchoolModuleRepository implements SchoolModuleRepository {
	private static final String DISABLED = "SELECT establishment_id, module FROM establishment_modules WHERE enabled = FALSE";

	private final NamedParameterJdbcTemplate jdbc;

	public JdbcSchoolModuleRepository(NamedParameterJdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public Set<SchoolModule> findDisabled(UUID establishmentId) {
		return findDisabled(Set.of(establishmentId)).getOrDefault(establishmentId, Set.of());
	}

	@Override
	public Map<UUID, Set<SchoolModule>> findDisabled(Collection<UUID> establishmentIds) {
		return establishmentIds.isEmpty() ? Map.of()
			: disabled(DISABLED + " AND establishment_id IN (:ids)", new MapSqlParameterSource("ids", establishmentIds));
	}

	@Override
	public Map<UUID, Set<SchoolModule>> findAllDisabled() {
		return disabled(DISABLED, new MapSqlParameterSource());
	}

	@Override
	public ResultPage<School> findSchools(String search, int page, int size) {
		String filter = " FROM establishments WHERE enabled = TRUE";
		var parameters = new MapSqlParameterSource("size", size).addValue("offset", (long) page * size);
		if (search != null && !search.isBlank()) {
			filter += " AND (" + ResultPage.FOLD + "name" + ResultPage.UNFOLD + " LIKE :search ESCAPE '!' OR "
				+ ResultPage.FOLD + "code" + ResultPage.UNFOLD + " LIKE :search ESCAPE '!')";
			parameters.addValue("search", ResultPage.pattern(search));
		}
		Long total = jdbc.queryForObject("SELECT COUNT(*)" + filter, parameters, Long.class);
		return new ResultPage<>(jdbc.query("SELECT id, code, name" + filter + " ORDER BY LOWER(name), id LIMIT :size OFFSET :offset",
			parameters, (rs, row) -> new School(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name"))),
			page, size, total == null ? 0 : total);
	}

	@Override
	public void save(UUID establishmentId, SchoolModule module, boolean enabled, String actor, Instant at) {
		var parameters = new MapSqlParameterSource("establishment", establishmentId).addValue("module", module.name())
			.addValue("enabled", enabled).addValue("actor", actor).addValue("at", at.atOffset(ZoneOffset.UTC));
		int updated = jdbc.update("""
			UPDATE establishment_modules SET enabled = :enabled, updated_by = :actor, updated_at = :at
			WHERE establishment_id = :establishment AND module = :module
			""", parameters);
		if (updated == 0) {
			jdbc.update("""
				INSERT INTO establishment_modules (establishment_id, module, enabled, updated_by, updated_at)
				VALUES (:establishment, :module, :enabled, :actor, :at)
				""", parameters);
		}
	}

	private Map<UUID, Set<SchoolModule>> disabled(String sql, MapSqlParameterSource parameters) {
		Map<UUID, Set<SchoolModule>> result = new HashMap<>();
		jdbc.query(sql, parameters, rs -> {
			result.computeIfAbsent(rs.getObject("establishment_id", UUID.class), ignored -> EnumSet.noneOf(SchoolModule.class))
				.add(SchoolModule.valueOf(rs.getString("module")));
		});
		return result;
	}
}
