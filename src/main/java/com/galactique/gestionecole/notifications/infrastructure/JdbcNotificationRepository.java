package com.galactique.gestionecole.notifications.infrastructure;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.galactique.gestionecole.notifications.application.GuardianNotice;
import com.galactique.gestionecole.notifications.application.NotificationRepository;
import com.galactique.gestionecole.notifications.application.NotificationSettings;

@Repository
public class JdbcNotificationRepository implements NotificationRepository {
	private final NamedParameterJdbcTemplate jdbc;

	public JdbcNotificationRepository(NamedParameterJdbcTemplate jdbc) { this.jdbc = jdbc; }

	@Override
	public Optional<NotificationSettings> findSettings(UUID establishmentId) {
		return jdbc.query("SELECT * FROM notification_settings WHERE establishment_id = :school", Map.of("school", establishmentId), (rs, row) ->
			new NotificationSettings(rs.getBoolean("sms_absence"), rs.getBoolean("sms_payment_reminder"), rs.getBoolean("sms_report_card"),
				rs.getInt("monthly_sms_limit"))).stream().findFirst();
	}

	@Override
	public void saveSettings(UUID establishmentId, NotificationSettings value, String username, Instant at) {
		var values = new MapSqlParameterSource("school", establishmentId).addValue("absence", value.smsAbsence()).addValue("payment", value.smsPaymentReminder())
			.addValue("card", value.smsReportCard()).addValue("limit", value.monthlySmsLimit()).addValue("by", username).addValue("at", utc(at));
		if (jdbc.update("UPDATE notification_settings SET sms_absence = :absence, sms_payment_reminder = :payment, sms_report_card = :card, "
			+ "monthly_sms_limit = :limit, updated_by = :by, updated_at = :at WHERE establishment_id = :school", values) == 0) {
			jdbc.update("INSERT INTO notification_settings (establishment_id, sms_absence, sms_payment_reminder, sms_report_card, monthly_sms_limit, updated_by, updated_at) "
				+ "VALUES (:school, :absence, :payment, :card, :limit, :by, :at)", values);
		}
	}

	@Override
	public Usage usage(UUID establishmentId, Instant since) {
		return jdbc.queryForObject("SELECT COUNT(CASE WHEN status IN ('PENDING', 'SENT') THEN 1 END) AS used, COUNT(CASE WHEN status = 'FAILED' THEN 1 END) AS failed "
			+ "FROM notification_messages WHERE establishment_id = :school AND created_at >= :since",
			new MapSqlParameterSource("school", establishmentId).addValue("since", utc(since)), (rs, row) -> new Usage(rs.getInt("used"), rs.getInt("failed")));
	}

	@Override
	public Optional<String> findFirstName(UUID studentId) {
		return jdbc.queryForList("SELECT first_name FROM students WHERE id = :id", Map.of("id", studentId), String.class).stream().findFirst();
	}

	@Override
	public List<Recipient> findRecipients(UUID studentId) {
		return jdbc.query("""
			SELECT g.id, l.phone AS school_phone, g.phone AS own_phone
			FROM guardian_student_links l JOIN guardians g ON g.id = l.guardian_id WHERE l.student_id = :student AND g.enabled = TRUE ORDER BY g.id
			""", Map.of("student", studentId), (rs, row) -> new Recipient(uuid(rs, "id"), rs.getString("school_phone") == null
				? rs.getString("own_phone") : rs.getString("school_phone")));
	}

	@Override
	public void enqueue(UUID guardianId, GuardianNotice notice, String body, Instant at) {
		jdbc.update("INSERT INTO notification_messages (id, establishment_id, guardian_id, student_id, kind, body, dedup_key, status, attempts, next_attempt_at, created_at) "
			+ "VALUES (:id, :school, :guardian, :student, :kind, :body, :key, 'PENDING', 0, :at, :at) ON CONFLICT DO NOTHING",
			new MapSqlParameterSource("id", UUID.randomUUID()).addValue("school", notice.establishmentId()).addValue("guardian", guardianId)
				.addValue("student", notice.studentId()).addValue("kind", notice.kind().name())
				.addValue("body", body).addValue("key", notice.kind() + ":" + notice.key()).addValue("at", utc(at)));
	}

	@Override
	public List<Message> findDue(Instant at, int limit) {
		return jdbc.query("""
			SELECT m.*, l.phone AS school_phone, g.phone AS own_phone FROM notification_messages m
			 JOIN guardians g ON g.id = m.guardian_id
			 LEFT JOIN guardian_student_links l ON l.guardian_id = m.guardian_id AND l.student_id = m.student_id
			WHERE m.status = 'PENDING' AND m.next_attempt_at <= :at ORDER BY m.next_attempt_at, m.id LIMIT :limit
			""", new MapSqlParameterSource("at", utc(at)).addValue("limit", limit), (rs, row) -> new Message(uuid(rs, "id"),
				rs.getString("body"), rs.getInt("attempts"),
				rs.getObject("created_at", OffsetDateTime.class).toInstant(), rs.getString("school_phone") == null ? rs.getString("own_phone")
				: rs.getString("school_phone")));
	}

	@Override
	public boolean claim(Message message, Instant retryAt) {
		return jdbc.update("UPDATE notification_messages SET attempts = attempts + 1, next_attempt_at = :retry WHERE id = :id AND status = 'PENDING' AND attempts = :attempts",
			new MapSqlParameterSource("id", message.id()).addValue("attempts", message.attempts()).addValue("retry", utc(retryAt))) > 0;
	}

	@Override
	public void close(UUID id, String status, Instant at) {
		jdbc.update("UPDATE notification_messages SET status = :status, sent_at = CASE WHEN :status = 'SENT' THEN :at ELSE NULL END WHERE id = :id",
			new MapSqlParameterSource("id", id).addValue("status", status).addValue("at", utc(at), java.sql.Types.TIMESTAMP_WITH_TIMEZONE));
	}

	private static UUID uuid(ResultSet rs, String column) throws SQLException { return rs.getObject(column, UUID.class); }

	private static OffsetDateTime utc(Instant at) { return OffsetDateTime.ofInstant(at, ZoneOffset.UTC); }
}
