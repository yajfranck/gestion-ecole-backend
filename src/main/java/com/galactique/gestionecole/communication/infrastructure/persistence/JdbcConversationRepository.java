package com.galactique.gestionecole.communication.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.galactique.gestionecole.communication.domain.Conversation;
import com.galactique.gestionecole.communication.domain.ConversationKind;
import com.galactique.gestionecole.communication.domain.ConversationMessage;
import com.galactique.gestionecole.communication.domain.ConversationRecipients;
import com.galactique.gestionecole.communication.domain.ConversationRecipients.EmployeeRecipient;
import com.galactique.gestionecole.communication.domain.ConversationRecipients.GuardianRecipient;
import com.galactique.gestionecole.communication.domain.ConversationRepository;
import com.galactique.gestionecole.communication.domain.ConversationViewer;
import com.galactique.gestionecole.communication.domain.Slice;

@Repository
public class JdbcConversationRepository implements ConversationRepository {
	private static final int PREVIEW_LENGTH = 140;
	private static final Set<UUID> NO_SCHOOL = Set.of(new UUID(0, 0));

	/** Boîte commune de l'école, plus les seules conversations internes dont le compte est participant. */
	private static final String SCHOOL_ACCESS = """
		c.establishment_id IN (:schools) AND EXISTS (
			SELECT 1 FROM employees me WHERE me.establishment_id = c.establishment_id AND me.enabled = TRUE
				AND me.user_account_id = :account AND (c.kind = 'SCHOOL_GUARDIAN' OR EXISTS (
					SELECT 1 FROM conversation_participants p WHERE p.conversation_id = c.id AND p.employee_id = me.id)))
		""";
	/** Le lien avec l'enfant est relu à chaque accès : son retrait ferme la conversation au tuteur. */
	private static final String GUARDIAN_ACCESS = """
		c.kind = 'SCHOOL_GUARDIAN' AND c.establishment_id IN (:schools) AND EXISTS (
			SELECT 1 FROM guardians me JOIN guardian_student_links l ON l.guardian_id = me.id
			JOIN students child ON child.id = l.student_id AND child.enabled = TRUE
			WHERE me.id = c.guardian_id AND l.student_id = c.student_id AND me.enabled = TRUE AND me.user_account_id = :account)
		""";
	private static final String UNREAD = """
		u.conversation_id = c.id AND u.entry_order > COALESCE((SELECT r.last_read_order FROM conversation_reads r
			WHERE r.conversation_id = c.id AND r.user_account_id = :account), 0)
			AND (u.sender_account_id IS NULL OR u.sender_account_id <> :account)
		""";

	private final NamedParameterJdbcTemplate jdbc;

	public JdbcConversationRepository(NamedParameterJdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public void insert(UUID conversationId, UUID establishmentId, ConversationKind kind, String subject, UUID studentId,
		UUID guardianId, Collection<UUID> employeeIds, Instant at) {
		jdbc.update("""
			INSERT INTO conversations (id, establishment_id, kind, subject, student_id, guardian_id, last_message_order,
				last_message_at, created_at)
			VALUES (:id, :school, :kind, :subject, :student, :guardian, 0, :at, :at)
			""", new MapSqlParameterSource("id", conversationId).addValue("school", establishmentId)
			.addValue("kind", kind.name()).addValue("subject", subject).addValue("student", studentId)
			.addValue("guardian", guardianId).addValue("at", utc(at)));
		for (UUID employeeId : employeeIds) {
			jdbc.update("""
				INSERT INTO conversation_participants (conversation_id, establishment_id, employee_id) VALUES (:id, :school, :employee)
				""", Map.of("id", conversationId, "school", establishmentId, "employee", employeeId));
		}
	}

	@Override
	public Optional<SentMessage> findSent(UUID senderAccountId, UUID clientMessageId) {
		return jdbc.query("""
			SELECT id, conversation_id, body FROM conversation_messages
			WHERE sender_account_id = :sender AND client_message_id = :client
			""", Map.of("sender", senderAccountId, "client", clientMessageId),
			(rs, row) -> new SentMessage(uuid(rs, "id"), uuid(rs, "conversation_id"), rs.getString("body"))).stream().findFirst();
	}

	@Override
	public void insertMessage(UUID conversationId, UUID messageId, UUID clientMessageId, UUID senderAccountId, String senderName,
		boolean fromSchool, String body, Instant at) {
		var parameters = new MapSqlParameterSource("id", messageId).addValue("conversation", conversationId)
			.addValue("sender", senderAccountId).addValue("name", senderName).addValue("school", fromSchool)
			.addValue("body", body).addValue("client", clientMessageId, java.sql.Types.OTHER).addValue("at", utc(at));
		jdbc.update("""
			INSERT INTO conversation_messages (id, conversation_id, sender_account_id, sender_name, from_school, body, client_message_id,
				sent_at)
			VALUES (:id, :conversation, :sender, :name, :school, :body, :client, :at)
			""", parameters);
		jdbc.update("""
			UPDATE conversations SET last_message_at = :at,
				last_message_order = (SELECT m.entry_order FROM conversation_messages m WHERE m.id = :id)
			WHERE id = :conversation
			""", parameters);
	}

	@Override
	public void lock(UUID conversationId) {
		jdbc.queryForList("SELECT id FROM conversations WHERE id = :id FOR UPDATE", Map.of("id", conversationId), UUID.class);
	}

	@Override
	public void close(UUID conversationId, String actor, Instant at) {
		jdbc.update("UPDATE conversations SET closed_at = :at, closed_by = :actor WHERE id = :id",
			new MapSqlParameterSource("id", conversationId).addValue("actor", actor).addValue("at", utc(at)));
	}

	@Override
	public void markRead(UUID conversationId, UUID accountId) {
		var parameters = Map.of("id", conversationId, "account", accountId);
		int updated = jdbc.update("""
			UPDATE conversation_reads SET last_read_order = (SELECT c.last_message_order FROM conversations c WHERE c.id = :id)
			WHERE conversation_id = :id AND user_account_id = :account
			""", parameters);
		if (updated == 0) {
			jdbc.update("""
				INSERT INTO conversation_reads (conversation_id, user_account_id, last_read_order)
				SELECT c.id, u.id, c.last_message_order FROM conversations c CROSS JOIN security_user_accounts u
				WHERE c.id = :id AND u.id = :account
				""", parameters);
		}
	}

	@Override
	public Optional<Conversation> find(ConversationViewer viewer, UUID conversationId) {
		return load(viewer, " AND c.id = :id", viewer(viewer).addValue("id", conversationId)).stream().findFirst();
	}

	@Override
	public Slice<Conversation> findPage(ConversationViewer viewer, ConversationKind kind, int page, int size) {
		String filter = kind == null ? "" : " AND c.kind = :kind";
		var parameters = viewer(viewer).addValue("kind", kind == null ? null : kind.name())
			.addValue("size", size).addValue("offset", (long) page * size);
		long total = count("SELECT COUNT(*) FROM conversations c WHERE " + access(viewer) + filter, parameters);
		return new Slice<>(load(viewer, filter + " ORDER BY c.last_message_order DESC LIMIT :size OFFSET :offset", parameters),
			page, size, total);
	}

	private List<Conversation> load(ConversationViewer viewer, String suffix, MapSqlParameterSource parameters) {
		List<Conversation> rows = jdbc.query("""
			SELECT c.*, e.name AS establishment_name, s.first_name AS student_first, s.last_name AS student_last,
				g.first_name AS guardian_first, g.last_name AS guardian_last, m.body AS last_body,
				(SELECT COUNT(*) FROM conversation_messages u WHERE %s AND %s) AS unread_count
			FROM conversations c JOIN establishments e ON e.id = c.establishment_id
			JOIN conversation_messages m ON m.conversation_id = c.id AND m.entry_order = c.last_message_order
			LEFT JOIN students s ON s.id = c.student_id
			LEFT JOIN guardians g ON g.id = c.guardian_id
			WHERE %s %s
			""".formatted(UNREAD, received(viewer), access(viewer), suffix), parameters, (rs, row) -> {
			String guardianName = name(rs, "guardian_first", "guardian_last");
			return new Conversation(uuid(rs, "id"), uuid(rs, "establishment_id"), rs.getString("establishment_name"),
				ConversationKind.valueOf(rs.getString("kind")), rs.getString("subject"), uuid(rs, "student_id"),
				name(rs, "student_first", "student_last"), uuid(rs, "guardian_id"), guardianName,
				guardianName == null ? List.of() : List.of(guardianName), instant(rs, "last_message_at"),
				preview(rs.getString("last_body")), rs.getLong("unread_count"), rs.getObject("closed_at") != null);
		});
		List<UUID> internal = rows.stream().filter(item -> item.kind() == ConversationKind.INTERNAL).map(Conversation::id).toList();
		if (internal.isEmpty()) {
			return rows;
		}
		Map<UUID, List<String>> names = new HashMap<>();
		jdbc.query("""
			SELECT p.conversation_id, m.first_name, m.last_name FROM conversation_participants p
			JOIN employees m ON m.id = p.employee_id WHERE p.conversation_id IN (:ids) ORDER BY m.last_name, m.first_name, m.id
			""", Map.of("ids", internal), rs -> {
			names.computeIfAbsent(uuid(rs, "conversation_id"), ignored -> new ArrayList<>()).add(name(rs, "first_name", "last_name"));
		});
		return rows.stream().map(item -> item.kind() != ConversationKind.INTERNAL ? item
			: new Conversation(item.id(), item.establishmentId(), item.establishmentName(), item.kind(), item.subject(), null, null,
				null, null, names.getOrDefault(item.id(), List.of()), item.lastMessageAt(), item.lastMessagePreview(),
				item.unreadCount(), item.closed())).toList();
	}

	@Override
	public Slice<ConversationMessage> findMessages(ConversationViewer viewer, UUID conversationId, int page, int size) {
		String from = " FROM conversation_messages m JOIN conversations c ON c.id = m.conversation_id WHERE c.id = :id AND " + access(viewer);
		var parameters = viewer(viewer).addValue("id", conversationId).addValue("size", size)
			.addValue("offset", (long) page * size);
		long total = count("SELECT COUNT(*)" + from, parameters);
		return new Slice<>(jdbc.query("SELECT m.*" + from + " ORDER BY m.entry_order DESC LIMIT :size OFFSET :offset", parameters,
			(rs, row) -> message(viewer, rs)), page, size, total);
	}

	@Override
	public Optional<ConversationMessage> findMessage(ConversationViewer viewer, UUID conversationId, UUID messageId) {
		return jdbc.query("SELECT m.* FROM conversation_messages m WHERE m.id = :id AND m.conversation_id = :conversation",
			Map.of("id", messageId, "conversation", conversationId), (rs, row) -> message(viewer, rs)).stream().findFirst();
	}

	@Override
	public long countUnread(ConversationViewer viewer) {
		if (viewer.schools().isEmpty()) {
			return 0;
		}
		return count("SELECT COUNT(*) FROM conversation_messages u JOIN conversations c ON c.id = u.conversation_id WHERE "
			+ UNREAD + " AND " + received(viewer) + " AND " + access(viewer), viewer(viewer));
	}

	@Override
	public boolean isReachableGuardian(UUID establishmentId, UUID guardianId, UUID studentId) {
		return count("""
			SELECT COUNT(*) FROM guardian_student_links l
			JOIN guardians g ON g.id = l.guardian_id AND g.enabled = TRUE AND g.user_account_id IS NOT NULL
			JOIN students s ON s.id = l.student_id AND s.enabled = TRUE
			WHERE l.guardian_id = :guardian AND l.student_id = :student AND s.establishment_id = :school
			""", new MapSqlParameterSource("guardian", guardianId).addValue("student", studentId)
			.addValue("school", establishmentId)) > 0;
	}

	@Override
	public int countReachableEmployees(UUID establishmentId, Collection<UUID> employeeIds) {
		return (int) count("""
			SELECT COUNT(*) FROM employees WHERE id IN (:ids) AND establishment_id = :school AND enabled = TRUE
				AND user_account_id IS NOT NULL
			""", new MapSqlParameterSource("ids", employeeIds).addValue("school", establishmentId));
	}

	@Override
	public ConversationRecipients findRecipients(UUID establishmentId, UUID excludedEmployeeId, String search, int limit) {
		var parameters = new MapSqlParameterSource("school", establishmentId).addValue("excluded", excludedEmployeeId)
			.addValue("limit", limit).addValue("search", search == null ? null : "%" + search.toLowerCase(Locale.ROOT)
				.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%");
		String employeeFilter = search == null ? "" : """
			AND (LOWER(m.first_name || ' ' || m.last_name) LIKE :search ESCAPE '!'
				OR LOWER(m.last_name || ' ' || m.first_name) LIKE :search ESCAPE '!')
			""";
		String guardianFilter = search == null ? "" : """
			AND (LOWER(g.first_name || ' ' || g.last_name) LIKE :search ESCAPE '!'
				OR LOWER(g.last_name || ' ' || g.first_name) LIKE :search ESCAPE '!'
				OR LOWER(s.first_name || ' ' || s.last_name) LIKE :search ESCAPE '!'
				OR LOWER(s.last_name || ' ' || s.first_name) LIKE :search ESCAPE '!'
				OR LOWER(s.student_number) LIKE :search ESCAPE '!')
			""";
		return new ConversationRecipients(jdbc.query("""
			SELECT m.id, m.first_name, m.last_name, p.name AS position_name FROM employees m
			JOIN positions p ON p.id = m.position_id
			WHERE m.establishment_id = :school AND m.enabled = TRUE AND m.user_account_id IS NOT NULL AND m.id <> :excluded %s
			ORDER BY m.last_name, m.first_name, m.id LIMIT :limit
			""".formatted(employeeFilter), parameters, (rs, row) -> new EmployeeRecipient(uuid(rs, "id"),
				name(rs, "first_name", "last_name"), rs.getString("position_name"))),
			jdbc.query("""
			SELECT g.id AS guardian_id, g.first_name AS guardian_first, g.last_name AS guardian_last,
				s.id AS student_id, s.first_name AS student_first, s.last_name AS student_last
			FROM guardian_student_links l
			JOIN guardians g ON g.id = l.guardian_id AND g.enabled = TRUE AND g.user_account_id IS NOT NULL
			JOIN students s ON s.id = l.student_id AND s.enabled = TRUE
			WHERE s.establishment_id = :school %s
			ORDER BY g.last_name, g.first_name, s.last_name, s.first_name, l.id LIMIT :limit
			""".formatted(guardianFilter), parameters, (rs, row) -> new GuardianRecipient(uuid(rs, "guardian_id"),
				name(rs, "guardian_first", "guardian_last"), uuid(rs, "student_id"), name(rs, "student_first", "student_last"))));
	}

	private static String access(ConversationViewer viewer) {
		return viewer.fromSchool() ? SCHOOL_ACCESS : GUARDIAN_ACCESS;
	}

	/** Dans la boîte commune, la réponse d'un collègue n'est pas un message reçu par l'école. */
	private static String received(ConversationViewer viewer) {
		return viewer.fromSchool() ? "(c.kind = 'INTERNAL' OR u.from_school = FALSE)" : "u.from_school = TRUE";
	}

	private static MapSqlParameterSource viewer(ConversationViewer viewer) {
		return new MapSqlParameterSource("account", viewer.accountId())
			.addValue("schools", viewer.schools().isEmpty() ? NO_SCHOOL : viewer.schools());
	}

	private static ConversationMessage message(ConversationViewer viewer, ResultSet rs) throws SQLException {
		boolean fromSchool = rs.getBoolean("from_school");
		return new ConversationMessage(uuid(rs, "id"), rs.getString("sender_name"),
			fromSchool == viewer.fromSchool() && viewer.accountId().equals(uuid(rs, "sender_account_id")), fromSchool,
			rs.getString("body"), instant(rs, "sent_at"));
	}

	private static String preview(String body) {
		if (body.codePointCount(0, body.length()) <= PREVIEW_LENGTH) {
			return body;
		}
		return body.substring(0, body.offsetByCodePoints(0, PREVIEW_LENGTH - 1)) + "…";
	}

	private static String name(ResultSet rs, String first, String last) throws SQLException {
		return rs.getString(last) == null ? null : rs.getString(first) + " " + rs.getString(last);
	}

	private long count(String sql, MapSqlParameterSource parameters) {
		Long value = jdbc.queryForObject(sql, parameters, Long.class);
		return value == null ? 0 : value;
	}

	private static UUID uuid(ResultSet rs, String column) throws SQLException {
		return rs.getObject(column, UUID.class);
	}

	private static Instant instant(ResultSet rs, String column) throws SQLException {
		OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
		return value == null ? null : value.toInstant();
	}

	private static OffsetDateTime utc(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}
}
