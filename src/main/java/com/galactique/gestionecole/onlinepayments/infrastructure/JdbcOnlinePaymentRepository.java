package com.galactique.gestionecole.onlinepayments.infrastructure;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.galactique.gestionecole.onlinepayments.application.OnlinePayment;
import com.galactique.gestionecole.onlinepayments.application.OnlinePayment.Status;
import com.galactique.gestionecole.onlinepayments.application.OnlinePaymentRepository;

@Repository
public class JdbcOnlinePaymentRepository implements OnlinePaymentRepository {
	private final JdbcTemplate jdbc;

	public JdbcOnlinePaymentRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

	@Override
	public Optional<Account> findActiveAccount(UUID establishmentId) {
		return jdbc.query("SELECT * FROM online_payment_accounts WHERE establishment_id = ? AND active = TRUE ORDER BY created_at DESC LIMIT 1", this::account, establishmentId)
			.stream().findFirst();
	}

	@Override
	public Optional<Account> findAccount(UUID id) { return jdbc.query("SELECT * FROM online_payment_accounts WHERE id = ?", this::account, id).stream().findFirst(); }

	@Override
	public void replaceAccount(UUID establishmentId, Account account) {
		jdbc.update("UPDATE online_payment_accounts SET active = FALSE WHERE establishment_id = ? AND active = TRUE", establishmentId);
		if (account != null) {
			jdbc.update("INSERT INTO online_payment_accounts (id, establishment_id, encrypted_key, key_hint, test_mode, active, created_by, created_at) VALUES (?, ?, ?, ?, ?, TRUE, ?, ?)",
				account.id(), establishmentId, account.encryptedKey(), account.keyHint(), account.testMode(), account.createdBy(), utc(account.createdAt()));
		}
	}

	@Override
	public void insert(OnlinePayment value, Instant nextCheckAt) {
		jdbc.update("INSERT INTO online_payments (id, establishment_id, academic_year_id, student_id, charge_id, account_id, fee_name, amount, currency, method_code, status, requested_by, created_at, checked_at, next_check_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
			value.id(), value.establishmentId(), value.academicYearId(), value.studentId(), value.chargeId(), value.accountId(), value.feeName(), value.amount(),
			value.currency(), value.methodCode(), value.status().name(), value.requestedBy(), utc(value.createdAt()), utc(value.checkedAt()), utc(nextCheckAt));
	}

	@Override
	public void attachCheckout(UUID id, String reference, String url) {
		jdbc.update("UPDATE online_payments SET provider_reference = ?, authorization_url = ? WHERE id = ?", reference, url, id);
	}

	@Override
	public Optional<OnlinePayment> find(UUID id) { return one("WHERE id = ?", id); }

	@Override
	public Optional<OnlinePayment> lock(UUID id) { return one("WHERE id = ? FOR UPDATE", id); }

	@Override
	public Optional<OnlinePayment> findPending(UUID chargeId) { return one("WHERE charge_id = ? AND status = 'PENDING' ORDER BY created_at DESC LIMIT 1", chargeId); }

	@Override
	public List<OnlinePayment> findForStudent(UUID establishmentId, UUID studentId, UUID academicYearId, int limit) {
		return list("WHERE establishment_id = ? AND student_id = ? AND academic_year_id = ? ORDER BY created_at DESC LIMIT ?", establishmentId, studentId, academicYearId, limit);
	}

	@Override
	public List<OnlinePayment> findForSchool(UUID establishmentId, Status status, int limit) {
		return status == null ? list("WHERE establishment_id = ? ORDER BY created_at DESC LIMIT ?", establishmentId, limit)
			: list("WHERE establishment_id = ? AND status = ? ORDER BY created_at DESC LIMIT ?", establishmentId, status.name(), limit);
	}

	@Override
	public int countToReview(UUID establishmentId) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM online_payments WHERE establishment_id = ? AND status = 'TO_REVIEW'", Integer.class, establishmentId);
	}

	@Override
	public List<OnlinePayment> findDue(Instant now, int limit) {
		return list("WHERE status = 'PENDING' AND next_check_at <= ? ORDER BY next_check_at LIMIT ?", utc(now), limit);
	}

	@Override
	public boolean claim(OnlinePayment payment, Instant now, Instant nextCheckAt) {
		return jdbc.update("UPDATE online_payments SET checked_at = ?, next_check_at = ? WHERE id = ? AND status = 'PENDING' AND checked_at = ?", utc(now), utc(nextCheckAt),
			payment.id(), utc(payment.checkedAt())) == 1;
	}

	@Override
	public void close(UUID id, Status status, String issue, UUID paymentId, Instant at) {
		jdbc.update("UPDATE online_payments SET status = ?, issue = ?, payment_id = ?, completed_at = COALESCE(completed_at, ?), authorization_url = NULL WHERE id = ?",
			status.name(), issue, paymentId, utc(at), id);
	}

	@Override
	public void resolve(UUID id, String actor, String note) {
		jdbc.update("UPDATE online_payments SET status = 'RESOLVED', resolved_by = ?, resolution_note = ? WHERE id = ?", actor, note, id);
	}

	private Optional<OnlinePayment> one(String where, Object... arguments) { return list(where, arguments).stream().findFirst(); }

	private List<OnlinePayment> list(String where, Object... arguments) {
		return jdbc.query("SELECT * FROM online_payments " + where, (rs, row) -> new OnlinePayment(uuid(rs, "id"), uuid(rs, "establishment_id"),
			uuid(rs, "academic_year_id"), uuid(rs, "student_id"), uuid(rs, "charge_id"), uuid(rs, "account_id"), rs.getString("fee_name"),
			rs.getBigDecimal("amount"), rs.getString("currency"), rs.getString("method_code"), Status.valueOf(rs.getString("status")),
			rs.getString("provider_reference"), rs.getString("authorization_url"), rs.getString("issue"), uuid(rs, "payment_id"), rs.getString("requested_by"),
			instant(rs, "created_at"), instant(rs, "checked_at"), instant(rs, "completed_at"), rs.getString("resolved_by"), rs.getString("resolution_note")), arguments);
	}

	private Account account(ResultSet rs, int row) throws SQLException {
		return new Account(uuid(rs, "id"), uuid(rs, "establishment_id"), rs.getString("encrypted_key"), rs.getString("key_hint"), rs.getBoolean("test_mode"),
			rs.getString("created_by"), instant(rs, "created_at"));
	}

	private static UUID uuid(ResultSet rs, String column) throws SQLException { return rs.getObject(column, UUID.class); }

	private static Instant instant(ResultSet rs, String column) throws SQLException {
		var value = rs.getObject(column, OffsetDateTime.class);
		return value == null ? null : value.toInstant();
	}

	private static OffsetDateTime utc(Instant at) { return OffsetDateTime.ofInstant(at, ZoneOffset.UTC); }
}
