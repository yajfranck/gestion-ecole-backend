package com.galactique.gestionecole.tuition.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Repository;

import com.galactique.gestionecole.shared.ResultPage;
import com.galactique.gestionecole.tuition.domain.CashClosing;
import com.galactique.gestionecole.tuition.domain.CashClosingRepository;

@Repository
public class JdbcCashClosingRepository implements CashClosingRepository {
	private final NamedParameterJdbcTemplate jdbc;

	public JdbcCashClosingRepository(NamedParameterJdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public Optional<Instant> firstPeriodStart(UUID establishmentId, String cashier) {
		return instant("SELECT MIN(period_start) AS value_at", establishmentId, cashier);
	}

	@Override
	public Optional<Instant> lastClosedAt(UUID establishmentId, String cashier) {
		return instant("SELECT MAX(closed_at) AS value_at", establishmentId, cashier);
	}

	@Override
	public List<CashClosing.Operation> findOpenOperations(UUID establishmentId, String cashier, Instant since) {
		return jdbc.query("""
			SELECT o.id, o.payment_method_code, o.currency, o.amount FROM cash_operations o
			WHERE o.establishment_id = :school AND LOWER(o.cashier) = LOWER(:cashier) AND o.operated_at >= :since
			 AND NOT EXISTS (SELECT 1 FROM cash_closing_operations c WHERE c.operation_id = o.id)
			""", scope(establishmentId, cashier).addValue("since", utc(since)), (rs, row) -> new CashClosing.Operation(
				rs.getObject("id", UUID.class), rs.getString("payment_method_code"), rs.getString("currency"), rs.getBigDecimal("amount")));
	}

	@Override
	public void save(CashClosing closing, Collection<UUID> operationIds) {
		jdbc.update("""
			INSERT INTO cash_closings (id, establishment_id, cashier, period_start, closed_at, comment)
			VALUES (:id, :school, :cashier, :start, :at, :comment)
			""", scope(closing.establishmentId(), closing.cashier()).addValue("id", closing.id())
				.addValue("start", utc(closing.periodStart())).addValue("at", utc(closing.closedAt())).addValue("comment", closing.comment()));
		jdbc.batchUpdate("""
			INSERT INTO cash_closing_lines (closing_id, payment_method_code, payment_method_name, currency, opening_float, received, returned, counted)
			VALUES (:id, :code, :name, :currency, :float, :received, :returned, :counted)
			""", closing.lines().stream().map(line -> new MapSqlParameterSource("id", closing.id())
				.addValue("code", line.paymentMethodCode()).addValue("name", line.paymentMethodName()).addValue("currency", line.currency())
				.addValue("float", line.openingFloat()).addValue("received", line.received()).addValue("returned", line.returned())
				.addValue("counted", line.counted())).toArray(SqlParameterSource[]::new));
		jdbc.batchUpdate("INSERT INTO cash_closing_operations (operation_id, closing_id) VALUES (:operation, :id)", operationIds.stream()
			.map(operation -> new MapSqlParameterSource("id", closing.id()).addValue("operation", operation)).toArray(SqlParameterSource[]::new));
	}

	@Override
	public Optional<CashClosing> find(UUID establishmentId, UUID id) {
		return closings(" WHERE c.establishment_id = :school AND c.id = :id",
			new MapSqlParameterSource("school", establishmentId).addValue("id", id)).stream().findFirst();
	}

	@Override
	public Optional<CashClosing> findForUpdate(UUID establishmentId, UUID id) {
		jdbc.queryForList("SELECT id FROM cash_closings WHERE id = :id FOR UPDATE", new MapSqlParameterSource("id", id));
		return find(establishmentId, id);
	}

	@Override
	public ResultPage<CashClosing> findPage(UUID establishmentId, String cashier, Instant from, Instant until, int page, int size) {
		String where = " WHERE c.establishment_id = :school" + (cashier == null ? "" : " AND LOWER(c.cashier) = LOWER(:cashier)")
			+ (from == null ? "" : " AND c.closed_at >= :from") + (until == null ? "" : " AND c.closed_at < :until");
		var parameters = scope(establishmentId, cashier).addValue("size", size).addValue("offset", (long) page * size);
		if (from != null) { parameters.addValue("from", utc(from)); }
		if (until != null) { parameters.addValue("until", utc(until)); }
		return new ResultPage<>(closings(where + " ORDER BY c.closed_at DESC, c.id LIMIT :size OFFSET :offset", parameters), page, size,
			jdbc.queryForObject("SELECT COUNT(*) FROM cash_closings c" + where, parameters, Long.class));
	}

	@Override
	public void verify(UUID id, String username, Instant at, String comment) {
		jdbc.update("UPDATE cash_closings SET verified_by = :by, verified_at = :at, verification_comment = :comment WHERE id = :id",
			new MapSqlParameterSource("id", id).addValue("by", username).addValue("at", utc(at)).addValue("comment", comment));
	}

	private List<CashClosing> closings(String filter, MapSqlParameterSource parameters) {
		Map<UUID, List<CashClosing.Line>> lines = new HashMap<>();
		var found = jdbc.query("SELECT c.* FROM cash_closings c" + filter, parameters, (rs, row) -> {
			UUID id = rs.getObject("id", UUID.class);
			lines.put(id, new ArrayList<>());
			return new CashClosing(id, rs.getObject("establishment_id", UUID.class), rs.getString("cashier"), instant(rs, "period_start"),
				instant(rs, "closed_at"), rs.getString("comment"), rs.getString("verified_by"), instant(rs, "verified_at"),
				rs.getString("verification_comment"), List.of());
		});
		if (found.isEmpty()) { return found; }
		jdbc.query("SELECT * FROM cash_closing_lines WHERE closing_id IN (:ids) ORDER BY currency, payment_method_name",
			new MapSqlParameterSource("ids", lines.keySet()), rs -> {
				lines.get(rs.getObject("closing_id", UUID.class)).add(new CashClosing.Line(rs.getString("payment_method_code"),
					rs.getString("payment_method_name"), rs.getString("currency"), rs.getBigDecimal("opening_float"),
					rs.getBigDecimal("received"), rs.getBigDecimal("returned"), rs.getBigDecimal("counted")));
			});
		return found.stream().map(item -> new CashClosing(item.id(), item.establishmentId(), item.cashier(), item.periodStart(), item.closedAt(),
			item.comment(), item.verifiedBy(), item.verifiedAt(), item.verificationComment(), lines.get(item.id()))).toList();
	}

	private Optional<Instant> instant(String select, UUID establishmentId, String cashier) {
		return Optional.ofNullable(jdbc.queryForObject(select + " FROM cash_closings WHERE establishment_id = :school AND LOWER(cashier) = LOWER(:cashier)",
			scope(establishmentId, cashier), (rs, row) -> instant(rs, "value_at")));
	}

	private static Instant instant(ResultSet rs, String column) throws SQLException {
		var value = rs.getObject(column, OffsetDateTime.class);
		return value == null ? null : value.toInstant();
	}

	private static OffsetDateTime utc(Instant at) { return at.atOffset(ZoneOffset.UTC); }

	private static MapSqlParameterSource scope(UUID establishmentId, String cashier) {
		return new MapSqlParameterSource("school", establishmentId).addValue("cashier", cashier);
	}
}
