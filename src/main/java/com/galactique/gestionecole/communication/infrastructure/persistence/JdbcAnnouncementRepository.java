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
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.galactique.gestionecole.communication.domain.Announcement;
import com.galactique.gestionecole.communication.domain.AnnouncementAudience;
import com.galactique.gestionecole.communication.domain.AnnouncementReader;
import com.galactique.gestionecole.communication.domain.AnnouncementRepository;
import com.galactique.gestionecole.communication.domain.AnnouncementStatus;
import com.galactique.gestionecole.communication.domain.ReceivedAnnouncement;
import com.galactique.gestionecole.communication.domain.Slice;

@Repository
public class JdbcAnnouncementRepository implements AnnouncementRepository {
	/** Liste vide interdite dans un IN : cet identifiant ne correspond à aucune école. */
	private static final Set<UUID> NO_SCHOOL = Set.of(new UUID(0, 0));

	/** L'élève {@code s} est visé par l'annonce {@code a}, avec ou sans ciblage par classe. */
	private static final String TARGETED_STUDENT = """
		(NOT EXISTS (SELECT 1 FROM announcement_classes c WHERE c.announcement_id = a.id)
			OR EXISTS (SELECT 1 FROM announcement_classes c
				JOIN enrollments n ON n.school_class_id = c.school_class_id AND n.academic_year_id = a.academic_year_id
					AND n.status = 'ACTIVE'
				WHERE c.announcement_id = a.id AND n.student_id = s.id))
		""";

	/** Une annonce reçue à deux titres reste une seule ligne : aucun titre n'ajoute de jointure. */
	private static final String RECEIVED = """
		FROM announcements a JOIN establishments e ON e.id = a.establishment_id AND e.enabled = TRUE
		LEFT JOIN announcement_reads r ON r.announcement_id = a.id AND r.user_account_id = :account
		WHERE a.status = 'PUBLISHED' AND (a.expires_at IS NULL OR a.expires_at > :now)
			AND ((a.audience IN ('ALL', 'STAFF') AND a.establishment_id IN (:staffSchools))
				OR (a.audience IN ('ALL', 'GUARDIANS') AND a.establishment_id IN (:guardianSchools) AND EXISTS (
					SELECT 1 FROM guardians g JOIN guardian_student_links l ON l.guardian_id = g.id
					JOIN students s ON s.id = l.student_id AND s.enabled = TRUE
					WHERE g.user_account_id = :account AND g.enabled = TRUE AND s.establishment_id = a.establishment_id
						AND %s)))
		""".formatted(TARGETED_STUDENT);

	private final NamedParameterJdbcTemplate jdbc;

	public JdbcAnnouncementRepository(NamedParameterJdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public void insert(Announcement announcement) {
		jdbc.update("""
			INSERT INTO announcements (id, establishment_id, academic_year_id, title, body, audience, status, published_at,
				expires_at, created_by, created_at, updated_at)
			VALUES (:id, :school, :year, :title, :body, :audience, :status, :published, :expires, :actor, :created, :updated)
			""", parameters(announcement));
		insertClasses(announcement);
	}

	@Override
	public void update(Announcement announcement) {
		jdbc.update("""
			UPDATE announcements SET academic_year_id = :year, title = :title, body = :body, audience = :audience,
				status = :status, published_at = :published, expires_at = :expires, updated_at = :updated
			WHERE id = :id AND establishment_id = :school
			""", parameters(announcement));
		jdbc.update("DELETE FROM announcement_classes WHERE announcement_id = :id", Map.of("id", announcement.id()));
		insertClasses(announcement);
	}

	private void insertClasses(Announcement announcement) {
		for (UUID schoolClassId : announcement.schoolClassIds()) {
			jdbc.update("""
				INSERT INTO announcement_classes (announcement_id, establishment_id, school_class_id) VALUES (:id, :school, :class)
				""", Map.of("id", announcement.id(), "school", announcement.establishmentId(), "class", schoolClassId));
		}
	}

	private static MapSqlParameterSource parameters(Announcement a) {
		return new MapSqlParameterSource("id", a.id()).addValue("school", a.establishmentId())
			.addValue("year", a.academicYearId()).addValue("title", a.title()).addValue("body", a.body())
			.addValue("audience", a.audience().name()).addValue("status", a.status().name())
			.addValue("published", utc(a.publishedAt())).addValue("expires", utc(a.expiresAt()))
			.addValue("actor", a.createdBy()).addValue("created", utc(a.createdAt())).addValue("updated", utc(a.updatedAt()));
	}

	@Override
	public boolean lock(UUID establishmentId, UUID announcementId) {
		return !jdbc.queryForList("SELECT id FROM announcements WHERE id = :id AND establishment_id = :school FOR UPDATE",
			Map.of("id", announcementId, "school", establishmentId), UUID.class).isEmpty();
	}

	@Override
	public Optional<Announcement> find(UUID establishmentId, UUID announcementId) {
		return load("WHERE a.id = :id AND a.establishment_id = :school",
			new MapSqlParameterSource("id", announcementId).addValue("school", establishmentId)).stream().findFirst();
	}

	@Override
	public Slice<Announcement> findPage(UUID establishmentId, AnnouncementStatus status, int page, int size) {
		String filter = "WHERE a.establishment_id = :school" + (status == null ? "" : " AND a.status = :status");
		var parameters = page(page, size).addValue("school", establishmentId)
			.addValue("status", status == null ? null : status.name());
		long total = count("SELECT COUNT(*) FROM announcements a " + filter, parameters);
		return new Slice<>(load(filter + " ORDER BY a.entry_order DESC LIMIT :size OFFSET :offset", parameters), page, size, total);
	}

	/** Trois requêtes au plus, quel que soit le nombre d'annonces de la page. */
	private List<Announcement> load(String filter, MapSqlParameterSource parameters) {
		record Counts(long read, long recipients) {
		}
		List<Announcement> rows = jdbc.query("SELECT a.* FROM announcements a " + filter, parameters,
			(rs, row) -> announcement(rs, List.of(), 0, 0));
		if (rows.isEmpty()) {
			return rows;
		}
		var ids = Map.of("ids", rows.stream().map(Announcement::id).toList());
		Map<UUID, List<UUID>> classes = new HashMap<>();
		jdbc.query("SELECT * FROM announcement_classes WHERE announcement_id IN (:ids) ORDER BY school_class_id", ids, rs -> {
			classes.computeIfAbsent(uuid(rs, "announcement_id"), ignored -> new ArrayList<>()).add(uuid(rs, "school_class_id"));
		});
		Map<UUID, Counts> counts = new HashMap<>();
		// UNION retire les doublons : un parent employé de l'école compte pour un destinataire.
		jdbc.query("""
			SELECT t.announcement_id, COUNT(*) AS recipient_count, COUNT(r.user_account_id) AS read_count FROM (
				SELECT a.id AS announcement_id, m.user_account_id AS account_id FROM announcements a
				JOIN employees m ON m.establishment_id = a.establishment_id AND m.enabled = TRUE AND m.user_account_id IS NOT NULL
				WHERE a.id IN (:ids) AND a.audience IN ('ALL', 'STAFF')
				UNION
				SELECT a.id, g.user_account_id FROM announcements a
				JOIN students s ON s.establishment_id = a.establishment_id AND s.enabled = TRUE
				JOIN guardian_student_links l ON l.student_id = s.id
				JOIN guardians g ON g.id = l.guardian_id AND g.enabled = TRUE AND g.user_account_id IS NOT NULL
				WHERE a.id IN (:ids) AND a.audience IN ('ALL', 'GUARDIANS') AND %s
			) t LEFT JOIN announcement_reads r ON r.announcement_id = t.announcement_id AND r.user_account_id = t.account_id
			GROUP BY t.announcement_id
			""".formatted(TARGETED_STUDENT), ids, rs -> {
			counts.put(uuid(rs, "announcement_id"), new Counts(rs.getLong("read_count"), rs.getLong("recipient_count")));
		});
		return rows.stream().map(item -> {
			Counts count = counts.getOrDefault(item.id(), new Counts(0, 0));
			return new Announcement(item.id(), item.establishmentId(), item.academicYearId(), item.title(), item.body(),
				item.audience(), classes.getOrDefault(item.id(), List.of()), item.status(), item.publishedAt(), item.expiresAt(),
				item.createdBy(), item.createdAt(), item.updatedAt(), count.read(), count.recipients());
		}).toList();
	}

	@Override
	public boolean yearExists(UUID establishmentId, UUID academicYearId) {
		return count("SELECT COUNT(*) FROM academic_years WHERE id = :id AND establishment_id = :school AND enabled = TRUE",
			new MapSqlParameterSource("id", academicYearId).addValue("school", establishmentId)) > 0;
	}

	@Override
	public int countClasses(UUID establishmentId, Collection<UUID> schoolClassIds) {
		return (int) count("SELECT COUNT(*) FROM school_classes WHERE id IN (:ids) AND establishment_id = :school AND enabled = TRUE",
			new MapSqlParameterSource("ids", schoolClassIds).addValue("school", establishmentId));
	}

	@Override
	public List<UUID> findStaffSchools(UUID accountId) {
		return jdbc.queryForList("""
			SELECT DISTINCT m.establishment_id FROM employees m
			JOIN establishments e ON e.id = m.establishment_id AND e.enabled = TRUE
			WHERE m.user_account_id = :account AND m.enabled = TRUE
			""", Map.of("account", accountId), UUID.class);
	}

	@Override
	public List<UUID> findGuardianSchools(UUID accountId) {
		return jdbc.queryForList("""
			SELECT DISTINCT s.establishment_id FROM guardians g
			JOIN guardian_student_links l ON l.guardian_id = g.id
			JOIN students s ON s.id = l.student_id AND s.enabled = TRUE
			JOIN establishments e ON e.id = s.establishment_id AND e.enabled = TRUE
			WHERE g.user_account_id = :account AND g.enabled = TRUE
			""", Map.of("account", accountId), UUID.class);
	}

	@Override
	public Slice<ReceivedAnnouncement> findReceived(AnnouncementReader reader, boolean unreadOnly, Instant now, int page,
		int size) {
		String from = RECEIVED + (unreadOnly ? " AND r.read_at IS NULL" : "");
		var parameters = reader(reader, now).addValue("size", size).addValue("offset", (long) page * size);
		long total = count("SELECT COUNT(*) " + from, parameters);
		return new Slice<>(jdbc.query("SELECT a.*, e.name AS establishment_name, r.read_at " + from
			+ " ORDER BY a.published_at DESC, a.entry_order DESC LIMIT :size OFFSET :offset", parameters,
			(rs, row) -> new ReceivedAnnouncement(uuid(rs, "id"), uuid(rs, "establishment_id"),
				rs.getString("establishment_name"), rs.getString("title"), rs.getString("body"), instant(rs, "published_at"),
				rs.getObject("read_at") != null)), page, size, total);
	}

	@Override
	public boolean isReceived(AnnouncementReader reader, UUID announcementId, Instant now) {
		return count("SELECT COUNT(*) " + RECEIVED + " AND a.id = :id", reader(reader, now).addValue("id", announcementId)) > 0;
	}

	@Override
	public long countUnread(AnnouncementReader reader, Instant now) {
		return count("SELECT COUNT(*) " + RECEIVED + " AND r.read_at IS NULL", reader(reader, now));
	}

	@Override
	public void markRead(UUID announcementId, UUID accountId, Instant at) {
		var parameters = new MapSqlParameterSource("id", announcementId).addValue("account", accountId).addValue("at", utc(at));
		if (count("SELECT COUNT(*) FROM announcement_reads WHERE announcement_id = :id AND user_account_id = :account", parameters) > 0) {
			return;
		}
		try {
			jdbc.update("INSERT INTO announcement_reads (announcement_id, user_account_id, read_at) VALUES (:id, :account, :at)", parameters);
		} catch (DuplicateKeyException exception) {
			// Deux onglets marquent la même annonce : elle est lue dans les deux cas.
		}
	}

	private static MapSqlParameterSource reader(AnnouncementReader reader, Instant now) {
		return new MapSqlParameterSource("account", reader.accountId()).addValue("now", utc(now))
			.addValue("staffSchools", reader.staffSchools().isEmpty() ? NO_SCHOOL : reader.staffSchools())
			.addValue("guardianSchools", reader.guardianSchools().isEmpty() ? NO_SCHOOL : reader.guardianSchools());
	}

	private long count(String sql, MapSqlParameterSource parameters) {
		Long value = jdbc.queryForObject(sql, parameters, Long.class);
		return value == null ? 0 : value;
	}

	private static MapSqlParameterSource page(int page, int size) {
		return new MapSqlParameterSource("size", size).addValue("offset", (long) page * size);
	}

	private static Announcement announcement(ResultSet rs, List<UUID> classes, long read, long recipients) throws SQLException {
		return new Announcement(uuid(rs, "id"), uuid(rs, "establishment_id"), uuid(rs, "academic_year_id"),
			rs.getString("title"), rs.getString("body"), AnnouncementAudience.valueOf(rs.getString("audience")), classes,
			AnnouncementStatus.valueOf(rs.getString("status")), instant(rs, "published_at"), instant(rs, "expires_at"),
			rs.getString("created_by"), instant(rs, "created_at"), instant(rs, "updated_at"), read, recipients);
	}

	private static UUID uuid(ResultSet rs, String column) throws SQLException {
		return rs.getObject(column, UUID.class);
	}

	private static Instant instant(ResultSet rs, String column) throws SQLException {
		OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
		return value == null ? null : value.toInstant();
	}

	private static OffsetDateTime utc(Instant instant) {
		return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
	}
}
