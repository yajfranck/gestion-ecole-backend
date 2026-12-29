package com.galactique.gestionecole.security.infrastructure.persistence;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.galactique.gestionecole.security.domain.PhoneAccessRepository;

@Repository
public class JdbcPhoneAccessRepository implements PhoneAccessRepository {
	private final JdbcTemplate jdbc;

	public JdbcPhoneAccessRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

	@Override
	public Optional<UUID> findAccount(String phone) {
		return jdbc.queryForList("SELECT user_account_id FROM phone_logins WHERE phone = ?", UUID.class, phone).stream().findFirst();
	}

	@Override
	public Optional<String> findPhone(UUID accountId) {
		return jdbc.queryForList("SELECT phone FROM phone_logins WHERE user_account_id = ?", String.class, accountId).stream().findFirst();
	}

	@Override
	public void grant(UUID accountId, String phone, Instant at) {
		if (jdbc.update("UPDATE phone_logins SET phone = ?, created_at = ? WHERE user_account_id = ?", phone, utc(at), accountId) == 0) {
			jdbc.update("INSERT INTO phone_logins (user_account_id, phone, created_at) VALUES (?, ?, ?)", accountId, phone, utc(at));
		}
	}

	@Override
	public void revoke(UUID accountId) { jdbc.update("DELETE FROM phone_logins WHERE user_account_id = ?", accountId); }

	@Override
	public int countCodes(String phone, Instant since) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM phone_codes WHERE phone = ? AND created_at > ?", Integer.class, phone, utc(since));
	}

	@Override
	public int countCodes(Instant since) { return jdbc.queryForObject("SELECT COUNT(*) FROM phone_codes WHERE created_at > ?", Integer.class, utc(since)); }

	@Override
	public void saveCode(UUID id, UUID accountId, String phone, Purpose purpose, String hash, Instant createdAt, Instant expiresAt) {
		jdbc.update("INSERT INTO phone_codes (id, user_account_id, phone, purpose, code_hash, attempts, created_at, expires_at, used) VALUES (?, ?, ?, ?, ?, 0, ?, ?, FALSE)",
			id, accountId, phone, purpose.name(), hash, utc(createdAt), utc(expiresAt));
	}

	@Override
	public void deleteCode(UUID id) { jdbc.update("DELETE FROM phone_codes WHERE id = ?", id); }

	@Override
	public Optional<Code> lockLatest(String phone, Purpose purpose) {
		return jdbc.query("SELECT * FROM phone_codes WHERE phone = ? AND purpose = ? AND used = FALSE ORDER BY created_at DESC LIMIT 1 FOR UPDATE", (rs, row) ->
			new Code(rs.getObject("id", UUID.class), rs.getObject("user_account_id", UUID.class), rs.getString("code_hash"), rs.getInt("attempts"),
				rs.getObject("expires_at", OffsetDateTime.class).toInstant()), phone, purpose.name()).stream().findFirst();
	}

	@Override
	public void recordAttempt(UUID codeId, boolean used) { jdbc.update("UPDATE phone_codes SET attempts = attempts + 1, used = ? WHERE id = ?", used, codeId); }

	@Override
	public void deleteCodesBefore(Instant at) { jdbc.update("DELETE FROM phone_codes WHERE created_at < ?", utc(at)); }

	private static OffsetDateTime utc(Instant at) { return OffsetDateTime.ofInstant(at, ZoneOffset.UTC); }
}
