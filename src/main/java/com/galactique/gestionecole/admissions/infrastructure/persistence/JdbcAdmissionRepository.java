package com.galactique.gestionecole.admissions.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.galactique.gestionecole.admissions.domain.Admission;
import com.galactique.gestionecole.admissions.domain.AdmissionDocument;
import com.galactique.gestionecole.admissions.domain.AdmissionRepository;
import com.galactique.gestionecole.admissions.domain.AdmissionSettings;
import com.galactique.gestionecole.admissions.domain.AdmissionStatus;
import com.galactique.gestionecole.establishments.domain.EstablishmentType;
import com.galactique.gestionecole.guardians.domain.GuardianRelationship;
import com.galactique.gestionecole.modules.domain.SchoolModule;
import com.galactique.gestionecole.shared.ResultPage;

@Repository
public class JdbcAdmissionRepository implements AdmissionRepository {
	private static final String OPEN_SCHOOLS = """
		 FROM establishments e WHERE e.enabled = TRUE
		 AND EXISTS (SELECT 1 FROM admission_settings s WHERE s.establishment_id = e.id AND s.open = TRUE)
		 AND NOT EXISTS (SELECT 1 FROM establishment_modules m WHERE m.establishment_id = e.id AND m.module = :module AND m.enabled = FALSE)
		 AND EXISTS (SELECT 1 FROM platform_licenses l JOIN license_offers o ON o.id = l.offer_id AND o.enabled = TRUE
		  JOIN license_offer_features f ON f.offer_id = o.id AND f.feature_code = :feature
		  WHERE l.establishment_id = e.id AND l.suspended_at IS NULL AND l.valid_from <= :now
		  AND (l.valid_until IS NULL OR l.valid_until > :now))
		""";
	private static final String ADMISSIONS = """
		SELECT r.*, e.name AS establishment_name, g.first_name AS guardian_first_name, g.last_name AS guardian_last_name,
		 g.email AS guardian_email
		""";
	private static final String FROM_ADMISSIONS =
		" FROM admission_requests r JOIN establishments e ON e.id = r.establishment_id JOIN guardians g ON g.id = r.guardian_id";
	private static final String IN_PROGRESS = " status IN ('DRAFT', 'SUBMITTED', 'CHANGES_REQUESTED', 'AWAITING_PAYMENT', 'INVITED')";

	private final NamedParameterJdbcTemplate jdbc;

	public JdbcAdmissionRepository(NamedParameterJdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public ResultPage<School> findSchools(EstablishmentType type, String search, Instant at, int page, int size) {
		String filter = OPEN_SCHOOLS;
		var parameters = schoolParameters(at).addValue("size", size).addValue("offset", (long) page * size);
		if (type != null) {
			filter += " AND EXISTS (SELECT 1 FROM establishment_types t WHERE t.establishment_id = e.id AND t.type = :type)";
			parameters.addValue("type", type.name());
		}
		if (search != null && !search.isBlank()) {
			filter += " AND (" + ResultPage.FOLD + "e.name" + ResultPage.UNFOLD + " LIKE :search ESCAPE '!' OR "
				+ ResultPage.FOLD + "e.city" + ResultPage.UNFOLD + " LIKE :search ESCAPE '!')";
			parameters.addValue("search", ResultPage.pattern(search));
		}
		return new ResultPage<>(schools(filter + " ORDER BY LOWER(e.name), e.id LIMIT :size OFFSET :offset", parameters),
			page, size, count(filter, parameters));
	}

	@Override
	public Optional<School> findOpenSchool(UUID establishmentId, Instant at) {
		return schools(OPEN_SCHOOLS + " AND e.id = :id", schoolParameters(at).addValue("id", establishmentId)).stream().findFirst();
	}

	@Override
	public AdmissionSettings findSettings(UUID establishmentId) {
		var parameters = new MapSqlParameterSource("school", establishmentId);
		var types = jdbc.query("""
			SELECT id, label, instructions, required FROM admission_document_types
			WHERE establishment_id = :school AND active = TRUE ORDER BY sort_order
			""", parameters, (rs, row) -> new AdmissionSettings.DocumentType(rs.getObject("id", UUID.class), rs.getString("label"),
				rs.getString("instructions"), rs.getBoolean("required")));
		return jdbc.query("SELECT open, instructions FROM admission_settings WHERE establishment_id = :school", parameters,
			(rs, row) -> new AdmissionSettings(rs.getBoolean("open"), rs.getString("instructions"), types))
			.stream().findFirst().orElseGet(() -> new AdmissionSettings(false, null, types));
	}

	@Override
	public void saveSettings(UUID establishmentId, AdmissionSettings settings, String actor, Instant at) {
		var parameters = new MapSqlParameterSource("school", establishmentId).addValue("open", settings.open())
			.addValue("instructions", settings.instructions()).addValue("actor", actor).addValue("at", utc(at));
		if (jdbc.update("""
			UPDATE admission_settings SET open = :open, instructions = :instructions, updated_by = :actor, updated_at = :at
			WHERE establishment_id = :school
			""", parameters) == 0) {
			jdbc.update("""
				INSERT INTO admission_settings (establishment_id, open, instructions, updated_by, updated_at)
				VALUES (:school, :open, :instructions, :actor, :at)
				""", parameters);
		}
		jdbc.update("UPDATE admission_document_types SET active = FALSE WHERE establishment_id = :school", parameters);
		int order = 0;
		for (var type : settings.documentTypes()) {
			var values = new MapSqlParameterSource("id", type.id() == null ? UUID.randomUUID() : type.id())
				.addValue("school", establishmentId).addValue("label", type.label()).addValue("instructions", type.instructions())
				.addValue("required", type.required()).addValue("order", order++);
			jdbc.update(type.id() == null ? """
				INSERT INTO admission_document_types (id, establishment_id, label, instructions, required, sort_order, active)
				VALUES (:id, :school, :label, :instructions, :required, :order, TRUE)
				""" : """
				UPDATE admission_document_types SET label = :label, instructions = :instructions, required = :required,
				 sort_order = :order, active = TRUE WHERE id = :id AND establishment_id = :school
				""", values);
		}
	}

	@Override
	public void lockGuardian(UUID guardianId) {
		jdbc.queryForList("SELECT id FROM guardians WHERE id = :id FOR UPDATE", new MapSqlParameterSource("id", guardianId));
	}

	@Override
	public long sumDocumentSizes(UUID guardianId) {
		return jdbc.queryForObject("""
			SELECT COALESCE(SUM(d.file_size), 0) FROM admission_documents d JOIN admission_requests r ON r.id = d.request_id
			WHERE r.guardian_id = :guardian
			""", new MapSqlParameterSource("guardian", guardianId), Long.class);
	}

	@Override
	public int countInProgress(UUID guardianId) {
		return (int) count(" FROM admission_requests WHERE guardian_id = :guardian AND" + IN_PROGRESS,
			new MapSqlParameterSource("guardian", guardianId));
	}

	@Override
	public boolean existsInProgress(UUID guardianId, UUID establishmentId, Admission.Details details, UUID excludedId) {
		return count(" FROM admission_requests WHERE guardian_id = :guardian AND establishment_id = :school"
			+ " AND child_date_of_birth = :childDateOfBirth AND LOWER(child_first_name) = LOWER(:childFirstName)"
			+ " AND LOWER(child_last_name) = LOWER(:childLastName)" + (excludedId == null ? "" : " AND id <> :id") + " AND" + IN_PROGRESS,
			details(details).addValue("guardian", guardianId).addValue("school", establishmentId).addValue("id", excludedId)) > 0;
	}

	@Override
	public UUID create(UUID establishmentId, UUID guardianId, Admission.Details details, Instant at) {
		UUID id = UUID.randomUUID();
		jdbc.update("""
			INSERT INTO admission_requests (id, establishment_id, guardian_id, child_first_name, child_last_name, child_date_of_birth,
			 requested_class_id, requested_level, relationship, phone, message, status, created_at)
			VALUES (:id, :school, :guardian, :childFirstName, :childLastName, :childDateOfBirth, :requestedClassId, :requestedLevel, :relationship,
			 :phone, :message, 'DRAFT', :at)
			""", details(details).addValue("id", id).addValue("school", establishmentId).addValue("guardian", guardianId)
				.addValue("at", utc(at)));
		return id;
	}

	@Override
	public void updateDetails(UUID id, Admission.Details details) {
		jdbc.update("""
			UPDATE admission_requests SET child_first_name = :childFirstName, child_last_name = :childLastName,
			 child_date_of_birth = :childDateOfBirth, requested_class_id = :requestedClassId, requested_level = :requestedLevel, relationship = :relationship,
			 phone = :phone, message = :message WHERE id = :id
			""", details(details).addValue("id", id));
	}

	@Override
	public void updateStatus(UUID id, AdmissionStatus status, String schoolMessage, Instant submittedAt, Instant decidedAt,
		String decidedBy) {
		jdbc.update("""
			UPDATE admission_requests SET status = :status, school_message = :message, submitted_at = :submitted,
			 decided_at = :decided, decided_by = COALESCE(:actor, decided_by) WHERE id = :id
			""", new MapSqlParameterSource("id", id).addValue("status", status.name()).addValue("message", schoolMessage)
				.addValue("submitted", utc(submittedAt)).addValue("decided", utc(decidedAt))
				.addValue("actor", decidedBy, java.sql.Types.VARCHAR));
	}

	@Override
	public void attachStudent(UUID id, UUID studentId) {
		jdbc.update("UPDATE admission_requests SET student_id = :student WHERE id = :id",
			new MapSqlParameterSource("id", id).addValue("student", studentId));
	}

	@Override
	public Optional<Admission> findById(UUID id) {
		return jdbc.query(ADMISSIONS + FROM_ADMISSIONS + " WHERE r.id = :id", new MapSqlParameterSource("id", id),
			JdbcAdmissionRepository::admission).stream().findFirst();
	}

	@Override
	public Optional<Admission> findAwaitingPayment(UUID studentId) {
		return jdbc.query(ADMISSIONS + FROM_ADMISSIONS + " WHERE r.student_id = :student AND r.status = 'AWAITING_PAYMENT'",
			new MapSqlParameterSource("student", studentId), JdbcAdmissionRepository::admission).stream().findFirst();
	}

	@Override
	public Optional<Admission> findByIdForUpdate(UUID id) {
		jdbc.queryForList("SELECT id FROM admission_requests WHERE id = :id FOR UPDATE", new MapSqlParameterSource("id", id));
		return findById(id);
	}

	@Override
	public ResultPage<Admission> findByGuardian(UUID guardianId, int page, int size) {
		return admissions(" WHERE r.guardian_id = :guardian", "r.created_at DESC, r.id", new MapSqlParameterSource("guardian", guardianId),
			page, size);
	}

	@Override
	public ResultPage<Admission> findByEstablishment(UUID establishmentId, AdmissionStatus status, String search, int page, int size) {
		String filter = " WHERE r.establishment_id = :school AND r.status NOT IN ('DRAFT', 'WITHDRAWN')";
		var parameters = new MapSqlParameterSource("school", establishmentId);
		if (status != null) {
			filter += " AND r.status = :status";
			parameters.addValue("status", status.name());
		}
		if (search != null && !search.isBlank()) {
			filter += " AND (" + ResultPage.FOLD + "r.child_first_name || ' ' || r.child_last_name" + ResultPage.UNFOLD + " LIKE :search ESCAPE '!' OR "
				+ ResultPage.FOLD + "r.child_last_name || ' ' || r.child_first_name" + ResultPage.UNFOLD + " LIKE :search ESCAPE '!' OR "
				+ ResultPage.FOLD + "g.first_name || ' ' || g.last_name" + ResultPage.UNFOLD + " LIKE :search ESCAPE '!' OR "
				+ ResultPage.FOLD + "g.email" + ResultPage.UNFOLD + " LIKE :search ESCAPE '!')";
			parameters.addValue("search", ResultPage.pattern(search));
		}
		// Les demandes à traiter d'abord, la plus ancienne en tête.
		return admissions(filter, "CASE WHEN r.status = 'SUBMITTED' THEN 0 ELSE 1 END, r.submitted_at, r.id", parameters, page, size);
	}

	@Override
	public List<AdmissionDocument> findDocuments(UUID requestId) {
		return jdbc.query("""
			SELECT d.*, t.label FROM admission_documents d JOIN admission_document_types t ON t.id = d.document_type_id
			WHERE d.request_id = :request ORDER BY t.sort_order, d.uploaded_at, d.id
			""", new MapSqlParameterSource("request", requestId), (rs, row) -> new AdmissionDocument(rs.getObject("id", UUID.class),
				rs.getObject("request_id", UUID.class), rs.getObject("document_type_id", UUID.class), rs.getString("label"),
				rs.getString("file_name"), rs.getString("media_type"), rs.getLong("file_size"), rs.getString("storage_key"),
				instant(rs, "uploaded_at")));
	}

	@Override
	public void addDocument(AdmissionDocument document) {
		jdbc.update("""
			INSERT INTO admission_documents (id, request_id, document_type_id, file_name, media_type, file_size, storage_key, uploaded_at)
			VALUES (:id, :request, :type, :name, :media, :size, :key, :at)
			""", new MapSqlParameterSource("id", document.id()).addValue("request", document.requestId())
				.addValue("type", document.documentTypeId()).addValue("name", document.fileName()).addValue("media", document.mediaType())
				.addValue("size", document.size()).addValue("key", document.storageKey()).addValue("at", utc(document.uploadedAt())));
	}

	@Override
	public void deleteDocument(UUID documentId) {
		jdbc.update("DELETE FROM admission_documents WHERE id = :id", new MapSqlParameterSource("id", documentId));
	}

	private ResultPage<Admission> admissions(String filter, String order, MapSqlParameterSource parameters, int page, int size) {
		long total = count(FROM_ADMISSIONS + filter, parameters);
		return new ResultPage<>(jdbc.query(ADMISSIONS + FROM_ADMISSIONS + filter + " ORDER BY " + order + " LIMIT :size OFFSET :offset",
			parameters.addValue("size", size).addValue("offset", (long) page * size), JdbcAdmissionRepository::admission), page, size, total);
	}

	private List<School> schools(String sql, MapSqlParameterSource parameters) {
		var schools = jdbc.query("SELECT e.id, e.name, e.city" + sql, parameters, (rs, row) -> new School(rs.getObject("id", UUID.class),
			rs.getString("name"), rs.getString("city"), Set.of()));
		var types = types(schools.stream().map(School::id).toList());
		return schools.stream().map(item -> new School(item.id(), item.name(), item.city(), types.getOrDefault(item.id(), Set.of()))).toList();
	}

	private Map<UUID, Set<EstablishmentType>> types(Collection<UUID> ids) {
		Map<UUID, Set<EstablishmentType>> result = new HashMap<>();
		if (!ids.isEmpty()) {
			jdbc.query("SELECT establishment_id, type FROM establishment_types WHERE establishment_id IN (:ids)",
				new MapSqlParameterSource("ids", new HashSet<>(ids)), rs -> {
					result.computeIfAbsent(rs.getObject("establishment_id", UUID.class), ignored -> EnumSet.noneOf(EstablishmentType.class))
						.add(EstablishmentType.valueOf(rs.getString("type")));
				});
		}
		return result;
	}

	private long count(String sql, MapSqlParameterSource parameters) {
		Long total = jdbc.queryForObject("SELECT COUNT(*)" + sql, parameters, Long.class);
		return total == null ? 0 : total;
	}

	private static MapSqlParameterSource schoolParameters(Instant at) {
		return new MapSqlParameterSource("now", utc(at)).addValue("module", SchoolModule.ADMISSIONS.name())
			.addValue("feature", SchoolModule.ADMISSIONS.feature().name());
	}

	private static MapSqlParameterSource details(Admission.Details details) {
		return new MapSqlParameterSource("childFirstName", details.childFirstName()).addValue("childLastName", details.childLastName())
			.addValue("childDateOfBirth", details.childDateOfBirth()).addValue("requestedClassId", details.requestedClassId())
			.addValue("requestedLevel", details.requestedLevel())
			.addValue("relationship", details.relationship().name()).addValue("phone", details.phone()).addValue("message", details.message());
	}

	private static Admission admission(ResultSet rs, int row) throws SQLException {
		return new Admission(rs.getObject("id", UUID.class), rs.getObject("establishment_id", UUID.class), rs.getString("establishment_name"),
			rs.getObject("guardian_id", UUID.class), rs.getString("guardian_first_name"), rs.getString("guardian_last_name"),
			rs.getString("guardian_email"), new Admission.Details(rs.getString("child_first_name"), rs.getString("child_last_name"),
				rs.getObject("child_date_of_birth", LocalDate.class), rs.getObject("requested_class_id", UUID.class), rs.getString("requested_level"),
				GuardianRelationship.valueOf(rs.getString("relationship")), rs.getString("phone"), rs.getString("message")),
			AdmissionStatus.valueOf(rs.getString("status")), rs.getString("school_message"), rs.getObject("student_id", UUID.class),
			instant(rs, "created_at"), instant(rs, "submitted_at"), instant(rs, "decided_at"));
	}

	private static Instant instant(ResultSet rs, String column) throws SQLException {
		Timestamp value = rs.getTimestamp(column);
		return value == null ? null : value.toInstant();
	}

	private static java.time.OffsetDateTime utc(Instant at) {
		return at == null ? null : at.atOffset(ZoneOffset.UTC);
	}
}
