package com.galactique.gestionecole.security.infrastructure.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.galactique.gestionecole.security.domain.PasswordReset;
import com.galactique.gestionecole.security.domain.PasswordResetRepository;

@Repository
public class JdbcPasswordResetRepository implements PasswordResetRepository {
	private final JdbcTemplate jdbc;

	public JdbcPasswordResetRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public int countSince(UUID userAccountId, Instant since) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM password_resets WHERE user_account_id = ? AND created_at > ?",
			Integer.class, userAccountId, Timestamp.from(since));
	}

	@Override
	public void save(PasswordReset reset) {
		jdbc.update("""
			INSERT INTO password_resets (id, user_account_id, email, token_hash, created_at, expires_at) VALUES (?, ?, ?, ?, ?, ?)
			""", reset.id(), reset.userAccountId(), reset.email(), reset.tokenHash(), Timestamp.from(reset.createdAt()),
			Timestamp.from(reset.expiresAt()));
	}

	@Override
	public Optional<PasswordReset> findByTokenHashForUpdate(String tokenHash) {
		return jdbc.query("SELECT * FROM password_resets WHERE token_hash = ? FOR UPDATE", (rs, row) -> {
			Timestamp used = rs.getTimestamp("used_at");
			return new PasswordReset(rs.getObject("id", UUID.class), rs.getObject("user_account_id", UUID.class),
				rs.getString("email"), rs.getString("token_hash"), rs.getTimestamp("created_at").toInstant(),
				rs.getTimestamp("expires_at").toInstant(), used == null ? null : used.toInstant());
		}, tokenHash).stream().findFirst();
	}

	@Override
	public void consumeAll(UUID userAccountId, Instant at) {
		jdbc.update("UPDATE password_resets SET used_at = ? WHERE user_account_id = ? AND used_at IS NULL", Timestamp.from(at),
			userAccountId);
	}

	@Override
	public void delete(UUID id) {
		jdbc.update("DELETE FROM password_resets WHERE id = ?", id);
	}

	@Override
	public void deleteExpiredBefore(Instant limit) {
		jdbc.update("DELETE FROM password_resets WHERE expires_at < ?", Timestamp.from(limit));
	}
}
