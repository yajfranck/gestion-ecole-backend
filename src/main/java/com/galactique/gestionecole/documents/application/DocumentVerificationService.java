package com.galactique.gestionecole.documents.application;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.documents.application.DocumentVerification.Status;
import com.galactique.gestionecole.shared.DisplayGrade;

/** Un document garde le même code à chaque impression. Le code est aléatoire : il ne se devine pas à partir d'un autre. */
@Service
public class DocumentVerificationService {
	private static final int CODE_BYTES = 18;

	private final JdbcTemplate jdbc;
	private final Clock clock;
	private final SecureRandom random = new SecureRandom();

	public DocumentVerificationService(JdbcTemplate jdbc, Clock clock) {
		this.jdbc = jdbc;
		this.clock = clock;
	}

	@Transactional
	public String codeFor(UUID establishmentId, DocumentType type, UUID subjectId) {
		var existing = find(type, subjectId);
		if (existing != null) {
			return existing;
		}
		byte[] bytes = new byte[CODE_BYTES];
		random.nextBytes(bytes);
		// Deux impressions simultanées : la première inscrite l'emporte, les deux relisent son code.
		jdbc.update("INSERT INTO document_verifications (code, establishment_id, document_type, subject_id, created_at) "
			+ "VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING", Base64.getUrlEncoder().withoutPadding().encodeToString(bytes),
			establishmentId, type.name(), subjectId, OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
		return find(type, subjectId);
	}

	/** Lecture publique : seule la personne qui tient le document connaît son code. */
	@Transactional(readOnly = true)
	public DocumentVerification verify(String code) {
		record Target(DocumentType type, UUID subjectId) { }
		Target target = jdbc.query("SELECT document_type, subject_id FROM document_verifications WHERE code = ?",
			(rs, row) -> new Target(DocumentType.valueOf(rs.getString(1)), rs.getObject(2, UUID.class)), code)
			.stream().findFirst().orElseThrow(DocumentNotFoundException::new);
		return (switch (target.type()) {
			case PAYMENT_RECEIPT -> jdbc.query("""
				SELECT e.name AS school, e.code AS school_code, y.name AS school_year, p.receipt_number, c.student_first_name,
				 c.student_last_name, c.name AS fee, p.amount, p.currency, p.received_at,
				 COALESCE((SELECT SUM(r.amount) FROM tuition_payment_reversals r WHERE r.payment_id = p.id), 0) AS reversed
				FROM tuition_payments p JOIN student_fee_charges c ON c.id = p.charge_id
				 JOIN establishments e ON e.id = p.establishment_id JOIN academic_years y ON y.id = c.academic_year_id
				WHERE p.id = ?
				""", (rs, row) -> receipt(rs), target.subjectId());
			case ENROLLMENT_CERTIFICATE -> jdbc.query("""
				SELECT e.name AS school, e.code AS school_code, y.name AS school_year, s.student_number, s.first_name, s.last_name,
				 k.name AS class_name, k.series, n.status, n.created_at
				FROM enrollments n JOIN students s ON s.id = n.student_id JOIN establishments e ON e.id = n.establishment_id
				 JOIN academic_years y ON y.id = n.academic_year_id JOIN school_classes k ON k.id = n.school_class_id
				WHERE n.id = ?
				""", (rs, row) -> certificate(rs), target.subjectId());
			case REPORT_CARD -> jdbc.query("""
				SELECT e.name AS school, e.code AS school_code, y.name AS school_year, s.student_number, s.first_name, s.last_name,
				 c.scope_name, c.average, c.scale, c.rank_position, c.ranked_count, c.published, c.published_at
				FROM report_cards c JOIN students s ON s.id = c.student_id JOIN establishments e ON e.id = c.establishment_id
				 JOIN academic_years y ON y.id = c.academic_year_id WHERE c.id = ?
				""", (rs, row) -> reportCard(rs), target.subjectId());
		}).stream().findFirst().orElseThrow(DocumentNotFoundException::new);
	}

	private String find(DocumentType type, UUID subjectId) {
		return jdbc.query("SELECT code FROM document_verifications WHERE document_type = ? AND subject_id = ?",
			(rs, row) -> rs.getString(1), type.name(), subjectId).stream().findFirst().orElse(null);
	}

	private static DocumentVerification receipt(ResultSet rs) throws SQLException {
		BigDecimal amount = rs.getBigDecimal("amount");
		BigDecimal reversed = rs.getBigDecimal("reversed");
		Status status = reversed.signum() == 0 ? Status.VALID
			: reversed.compareTo(amount) >= 0 ? Status.CANCELLED : Status.PARTIALLY_REVERSED;
		return new DocumentVerification(DocumentType.PAYMENT_RECEIPT, status, rs.getString("school"), rs.getString("school_code"),
			rs.getString("school_year"), rs.getString("receipt_number"),
			rs.getString("student_last_name") + " " + rs.getString("student_first_name"), rs.getString("fee"), amount,
			rs.getString("currency"), reversed, rs.getObject("received_at", OffsetDateTime.class).toInstant());
	}

	/** Un bulletin retiré pour correction n'est plus valable tant qu'il n'est pas republié. */
	private static DocumentVerification reportCard(ResultSet rs) throws SQLException {
		String result = rs.getBigDecimal("average") == null ? "" : " : " + DisplayGrade.format(rs.getBigDecimal("average")) + "/"
			+ DisplayGrade.format(rs.getBigDecimal("scale")) + ", rang " + rs.getInt("rank_position") + " sur " + rs.getInt("ranked_count");
		return new DocumentVerification(DocumentType.REPORT_CARD, rs.getBoolean("published") ? Status.VALID : Status.CANCELLED,
			rs.getString("school"), rs.getString("school_code"), rs.getString("school_year"), rs.getString("student_number"),
			rs.getString("last_name") + " " + rs.getString("first_name"), rs.getString("scope_name") + result, null, null, null,
			rs.getObject("published_at", OffsetDateTime.class).toInstant());
	}

	private static DocumentVerification certificate(ResultSet rs) throws SQLException {
		String series = rs.getString("series");
		return new DocumentVerification(DocumentType.ENROLLMENT_CERTIFICATE,
			"ACTIVE".equals(rs.getString("status")) ? Status.VALID : Status.CANCELLED, rs.getString("school"),
			rs.getString("school_code"), rs.getString("school_year"), rs.getString("student_number"),
			rs.getString("last_name") + " " + rs.getString("first_name"),
			series == null ? rs.getString("class_name") : rs.getString("class_name") + " " + series, null, null, null,
			rs.getObject("created_at", OffsetDateTime.class).toInstant());
	}
}
