package com.galactique.gestionecole.technicaladmins.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.galactique.gestionecole.technicaladmins.domain.TechnicalAdmin;
import com.galactique.gestionecole.technicaladmins.domain.TechnicalAdminRepository;

@Repository
public class JdbcTechnicalAdminRepository implements TechnicalAdminRepository {
	private final JdbcTemplate jdbc;

	public JdbcTechnicalAdminRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public List<TechnicalAdmin> findAll() {
		return jdbc.query("SELECT * FROM technical_administrators ORDER BY last_name, first_name, email", this::map);
	}

	@Override
	public Optional<TechnicalAdmin> findByEmail(String email) {
		return jdbc.query("SELECT * FROM technical_administrators WHERE email = ?", this::map, email).stream().findFirst();
	}

	@Override
	public Optional<TechnicalAdmin> findByIdForUpdate(UUID id) {
		return jdbc.query("SELECT * FROM technical_administrators WHERE id = ? FOR UPDATE", this::map, id).stream().findFirst();
	}

	@Override
	public Optional<TechnicalAdmin> findByTokenHashForUpdate(String tokenHash) {
		return jdbc.query("SELECT * FROM technical_administrators WHERE invitation_token_hash = ? FOR UPDATE", this::map, tokenHash)
			.stream().findFirst();
	}

	@Override
	public void save(TechnicalAdmin admin) {
		jdbc.update("""
			INSERT INTO technical_administrators (id, first_name, last_name, email, user_account_id, enabled,
				invitation_token_hash, invitation_expires_at, created_by, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
			""", admin.id(), admin.firstName(), admin.lastName(), admin.email(), admin.userAccountId(), admin.enabled(),
			admin.invitationTokenHash(), timestamp(admin.invitationExpiresAt()), admin.createdBy(), timestamp(admin.createdAt()));
	}

	@Override
	public void setInvitation(UUID id, String tokenHash, Instant expiresAt) {
		jdbc.update("UPDATE technical_administrators SET invitation_token_hash = ?, invitation_expires_at = ? WHERE id = ?",
			tokenHash, timestamp(expiresAt), id);
	}

	@Override
	public void restoreInvitation(UUID id, String failedTokenHash, String previousTokenHash, Instant previousExpiresAt) {
		jdbc.update("""
			UPDATE technical_administrators SET invitation_token_hash = ?, invitation_expires_at = ?
			WHERE id = ? AND invitation_token_hash = ?
			""", previousTokenHash, timestamp(previousExpiresAt), id, failedTokenHash);
	}

	@Override
	public void activate(UUID id, UUID userAccountId) {
		jdbc.update("""
			UPDATE technical_administrators SET user_account_id = ?, invitation_token_hash = NULL, invitation_expires_at = NULL
			WHERE id = ?
			""", userAccountId, id);
	}

	@Override
	public void setEnabled(UUID id, boolean enabled) {
		jdbc.update("UPDATE technical_administrators SET enabled = ? WHERE id = ?", enabled, id);
	}

	private TechnicalAdmin map(ResultSet rs, int row) throws SQLException {
		Timestamp expires = rs.getTimestamp("invitation_expires_at");
		return new TechnicalAdmin(rs.getObject("id", UUID.class), rs.getString("first_name"), rs.getString("last_name"),
			rs.getString("email"), rs.getObject("user_account_id", UUID.class), rs.getBoolean("enabled"),
			rs.getString("invitation_token_hash"), expires == null ? null : expires.toInstant(), rs.getString("created_by"),
			rs.getTimestamp("created_at").toInstant());
	}

	private static Timestamp timestamp(Instant instant) {
		return instant == null ? null : Timestamp.from(instant);
	}
}
