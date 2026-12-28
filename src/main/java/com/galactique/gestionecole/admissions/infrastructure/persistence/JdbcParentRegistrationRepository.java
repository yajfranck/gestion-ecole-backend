package com.galactique.gestionecole.admissions.infrastructure.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.galactique.gestionecole.admissions.domain.ParentRegistration;
import com.galactique.gestionecole.admissions.domain.ParentRegistrationRepository;

@Repository
public class JdbcParentRegistrationRepository implements ParentRegistrationRepository {
	private final JdbcTemplate jdbc;

	public JdbcParentRegistrationRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public int countSince(Instant since) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM parent_registrations WHERE created_at > ?", Integer.class, Timestamp.from(since));
	}

	@Override
	public int countSince(String email, Instant since) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM parent_registrations WHERE email = ? AND created_at > ?", Integer.class,
			email, Timestamp.from(since));
	}

	@Override
	public void save(ParentRegistration item) {
		jdbc.update("""
			INSERT INTO parent_registrations (id, first_name, last_name, email, phone, token_hash, created_at, expires_at)
			VALUES (?, ?, ?, ?, ?, ?, ?, ?)
			""", item.id(), item.firstName(), item.lastName(), item.email(), item.phone(), item.tokenHash(),
			Timestamp.from(item.createdAt()), Timestamp.from(item.expiresAt()));
	}

	@Override
	public Optional<ParentRegistration> findByTokenHashForUpdate(String tokenHash) {
		return jdbc.query("SELECT * FROM parent_registrations WHERE token_hash = ? FOR UPDATE", (rs, row) -> {
			Timestamp confirmed = rs.getTimestamp("confirmed_at");
			return new ParentRegistration(rs.getObject("id", UUID.class), rs.getString("first_name"), rs.getString("last_name"),
				rs.getString("email"), rs.getString("phone"), rs.getString("token_hash"), rs.getTimestamp("created_at").toInstant(),
				rs.getTimestamp("expires_at").toInstant(), confirmed == null ? null : confirmed.toInstant());
		}, tokenHash).stream().findFirst();
	}

	@Override
	public void confirm(UUID id, String email, Instant at) {
		jdbc.update("UPDATE parent_registrations SET confirmed_at = ? WHERE id = ? OR (email = ? AND confirmed_at IS NULL)",
			Timestamp.from(at), id, email);
	}

	@Override
	public void delete(UUID id) {
		jdbc.update("DELETE FROM parent_registrations WHERE id = ?", id);
	}

	@Override
	public void deleteExpiredBefore(Instant limit) {
		jdbc.update("DELETE FROM parent_registrations WHERE expires_at < ?", Timestamp.from(limit));
	}
}
