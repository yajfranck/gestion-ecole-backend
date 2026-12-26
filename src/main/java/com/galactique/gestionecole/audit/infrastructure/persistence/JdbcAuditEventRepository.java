package com.galactique.gestionecole.audit.infrastructure.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.galactique.gestionecole.audit.domain.AuditEvent;
import com.galactique.gestionecole.audit.domain.AuditEventPage;
import com.galactique.gestionecole.audit.domain.AuditEventQuery;
import com.galactique.gestionecole.audit.domain.AuditEventRepository;
import com.galactique.gestionecole.audit.domain.AuditOutcome;

@Repository
public class JdbcAuditEventRepository implements AuditEventRepository {
	private final NamedParameterJdbcTemplate jdbc;

	public JdbcAuditEventRepository(NamedParameterJdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public void add(AuditEvent event) {
		jdbc.getJdbcTemplate().update("""
			INSERT INTO audit_events (id, occurred_at, establishment_id, actor, action, http_method, route, resource_id,
				http_status, outcome, request_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
			""", event.id(), Timestamp.from(event.occurredAt()), event.establishmentId(), event.actor(), event.action(),
			event.method(), event.route(), event.resourceId(), event.status(), event.outcome().name(), event.requestId());
	}

	@Override
	public int deleteBefore(Instant limit) {
		return jdbc.getJdbcTemplate().update("DELETE FROM audit_events WHERE occurred_at < ?", Timestamp.from(limit));
	}

	@Override
	public AuditEventPage findPage(AuditEventQuery query) {
		var parameters = new MapSqlParameterSource("limit", query.size())
			.addValue("offset", (long) query.page() * query.size());
		StringBuilder where = new StringBuilder(" WHERE 1 = 1");
		if (query.establishmentId() != null) {
			where.append(" AND a.establishment_id = :establishment");
			parameters.addValue("establishment", query.establishmentId());
		}
		if (query.from() != null) {
			where.append(" AND a.occurred_at >= :from");
			parameters.addValue("from", Timestamp.from(query.from()));
		}
		if (query.to() != null) {
			where.append(" AND a.occurred_at < :to");
			parameters.addValue("to", Timestamp.from(query.to()));
		}
		if (query.actor() != null) {
			// Les jokers saisis sont recherchés littéralement.
			where.append(" AND LOWER(a.actor) LIKE :actor ESCAPE '!'");
			parameters.addValue("actor", "%" + query.actor().toLowerCase(Locale.ROOT)
				.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%");
		}
		if (query.action() != null) {
			where.append(" AND a.action = :action");
			parameters.addValue("action", query.action());
		}
		if (query.outcome() != null) {
			where.append(" AND a.outcome = :outcome");
			parameters.addValue("outcome", query.outcome().name());
		}
		Long total = jdbc.queryForObject("SELECT COUNT(*) FROM audit_events a" + where, parameters, Long.class);
		var content = jdbc.query("SELECT a.*, e.name AS establishment_name FROM audit_events a"
			+ " LEFT JOIN establishments e ON e.id = a.establishment_id" + where
			+ " ORDER BY a.occurred_at DESC, a.id DESC LIMIT :limit OFFSET :offset", parameters, (rs, row) ->
				new AuditEvent(rs.getObject("id", UUID.class), rs.getTimestamp("occurred_at").toInstant(),
					rs.getObject("establishment_id", UUID.class), rs.getString("establishment_name"), rs.getString("actor"),
					rs.getString("action"), rs.getString("http_method"), rs.getString("route"), rs.getString("resource_id"),
					rs.getInt("http_status"), AuditOutcome.valueOf(rs.getString("outcome")), rs.getString("request_id")));
		return new AuditEventPage(content, query.page(), query.size(), total == null ? 0 : total);
	}
}
