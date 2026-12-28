package com.galactique.gestionecole.subscriptions.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.galactique.gestionecole.subscriptions.domain.BillingPeriod;
import com.galactique.gestionecole.subscriptions.domain.SaasInvoice;
import com.galactique.gestionecole.subscriptions.domain.SaasPayment;
import com.galactique.gestionecole.subscriptions.domain.SaasPaymentMethod;
import com.galactique.gestionecole.subscriptions.domain.Subscription;
import com.galactique.gestionecole.subscriptions.domain.SubscriptionEvent;
import com.galactique.gestionecole.subscriptions.domain.SubscriptionPage;
import com.galactique.gestionecole.subscriptions.domain.SubscriptionRepository;
import com.galactique.gestionecole.subscriptions.domain.SubscriptionStatus;
import com.galactique.gestionecole.subscriptions.domain.SubscriptionUsage;

@Repository
public class JdbcSubscriptionRepository implements SubscriptionRepository {
	private static final String SELECT = """
		SELECT s.*, e.name AS establishment_name, o.code AS offer_code, o.name AS offer_name
		FROM saas_subscriptions s
		JOIN establishments e ON e.id = s.establishment_id
		JOIN license_offers o ON o.id = s.offer_id
		""";
	private static final String COUNTED_ENROLLMENT = """
		FROM enrollments n JOIN academic_years y ON y.id = n.academic_year_id AND y.enabled = TRUE AND y.ends_on >= :today
		WHERE n.status = 'ACTIVE'
		""";

	private final NamedParameterJdbcTemplate jdbc;

	public JdbcSubscriptionRepository(NamedParameterJdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public void insert(Subscription s) {
		jdbc.update("""
			INSERT INTO saas_subscriptions (id, establishment_id, offer_id, status, price, currency, billing_period,
				starts_on, trial_ends_on, grace_days, payment_term_days, max_active_students, max_staff, max_campuses,
				created_by, created_at, updated_at)
			VALUES (:id, :establishment, :offer, :status, :price, :currency, :period, :starts, :trialEnds, :grace, :term,
				:students, :staff, :campuses, :actor, :at, :at)
			""", new MapSqlParameterSource("id", s.id()).addValue("establishment", s.establishmentId())
			.addValue("offer", s.offerId()).addValue("status", s.status().name()).addValue("price", s.price())
			.addValue("currency", s.currency()).addValue("period", s.billingPeriod().name())
			.addValue("starts", s.startsOn()).addValue("trialEnds", s.trialEndsOn()).addValue("grace", s.graceDays())
			.addValue("term", s.paymentTermDays()).addValue("students", s.maxActiveStudents())
			.addValue("staff", s.maxStaff()).addValue("campuses", s.maxCampuses()).addValue("actor", s.createdBy())
			.addValue("at", utc(s.createdAt())));
	}

	@Override
	public Optional<Subscription> find(UUID subscriptionId) {
		return first(jdbc.query(SELECT + "WHERE s.id = :id", Map.of("id", subscriptionId), (rs, row) -> subscription(rs)));
	}

	@Override
	public Optional<Subscription> findForUpdate(UUID subscriptionId) {
		List<UUID> locked = jdbc.queryForList("SELECT id FROM saas_subscriptions WHERE id = :id FOR UPDATE",
			Map.of("id", subscriptionId), UUID.class);
		return locked.isEmpty() ? Optional.empty() : find(subscriptionId);
	}

	@Override
	public Optional<Subscription> findLatest(UUID establishmentId) {
		return first(jdbc.query(SELECT + "WHERE s.establishment_id = :id ORDER BY s.entry_order DESC LIMIT 1",
			Map.of("id", establishmentId), (rs, row) -> subscription(rs)));
	}

	@Override
	public Optional<Subscription> lockCurrent(UUID establishmentId) {
		List<UUID> locked = jdbc.queryForList("""
			SELECT id FROM saas_subscriptions
			WHERE establishment_id = :id AND status NOT IN ('CANCELLED', 'EXPIRED') FOR UPDATE
			""", Map.of("id", establishmentId), UUID.class);
		return locked.isEmpty() ? Optional.empty() : find(locked.getFirst());
	}

	@Override
	public boolean hasEarlier(Subscription subscription) {
		return exists("SELECT COUNT(*) FROM saas_subscriptions WHERE establishment_id = :establishment AND entry_order < :entry",
			new MapSqlParameterSource("establishment", subscription.establishmentId()).addValue("entry", subscription.order()));
	}

	@Override
	public SubscriptionPage findPage(SubscriptionStatus status, int page, int size) {
		String filter = status == null ? "" : "WHERE s.status = :status ";
		var parameters = new MapSqlParameterSource("size", size).addValue("offset", (long) page * size)
			.addValue("status", status == null ? null : status.name());
		Long total = jdbc.queryForObject("SELECT COUNT(*) FROM saas_subscriptions s " + filter, parameters, Long.class);
		return new SubscriptionPage(jdbc.query(SELECT + filter + "ORDER BY s.entry_order DESC LIMIT :size OFFSET :offset",
			parameters, (rs, row) -> subscription(rs)), page, size, total == null ? 0 : total);
	}

	@Override
	public List<UUID> findIdsToRefresh() {
		return jdbc.queryForList("SELECT id FROM saas_subscriptions WHERE status <> 'CANCELLED' ORDER BY entry_order",
			Map.of(), UUID.class);
	}

	@Override
	public void updateState(Subscription s, Instant at) {
		jdbc.update("""
			UPDATE saas_subscriptions SET status = :status, manually_suspended = :manual, access_opened = :opened,
				license_id = :license, license_open = :open, updated_at = :at
			WHERE id = :id
			""", new MapSqlParameterSource("id", s.id()).addValue("status", s.status().name())
			.addValue("manual", s.manuallySuspended()).addValue("opened", s.accessOpened())
			.addValue("license", s.licenseId()).addValue("open", s.licenseOpen()).addValue("at", utc(at)));
	}

	@Override
	public void updateQuotas(UUID subscriptionId, Integer maxActiveStudents, Integer maxStaff, Integer maxCampuses, Instant at) {
		jdbc.update("""
			UPDATE saas_subscriptions SET max_active_students = :students, max_staff = :staff, max_campuses = :campuses,
				updated_at = :at
			WHERE id = :id
			""", new MapSqlParameterSource("id", subscriptionId)
			.addValue("students", maxActiveStudents, java.sql.Types.INTEGER).addValue("staff", maxStaff, java.sql.Types.INTEGER)
			.addValue("campuses", maxCampuses, java.sql.Types.INTEGER).addValue("at", utc(at)));
	}

	@Override
	public void insertInvoice(SaasInvoice invoice, String actor, Instant at) {
		jdbc.update("""
			INSERT INTO saas_invoices (id, subscription_id, invoice_number, period_index, period_start, period_end,
				amount, currency, issued_on, due_on, issued_by, issued_at)
			VALUES (:id, :subscription, :number, :index, :start, :end, :amount, :currency, :issued, :due, :actor, :at)
			""", new MapSqlParameterSource("id", invoice.id()).addValue("subscription", invoice.subscriptionId())
			.addValue("number", invoice.number()).addValue("index", invoice.periodIndex())
			.addValue("start", invoice.periodStart()).addValue("end", invoice.periodEnd())
			.addValue("amount", invoice.amount()).addValue("currency", invoice.currency())
			.addValue("issued", invoice.issuedOn()).addValue("due", invoice.dueOn()).addValue("actor", actor)
			.addValue("at", utc(at)));
	}

	@Override
	public void cancelInvoice(UUID invoiceId, String reason, String actor, Instant at) {
		jdbc.update("""
			UPDATE saas_invoices SET cancelled_at = :at, cancelled_by = :actor, cancellation_reason = :reason
			WHERE id = :id AND cancelled_at IS NULL
			""", new MapSqlParameterSource("id", invoiceId).addValue("reason", reason).addValue("actor", actor)
			.addValue("at", utc(at)));
	}

	@Override
	public long nextInvoiceNumber(int year) {
		// Le verrou commun évite deux créations concurrentes de la première ligne d'une année.
		jdbc.queryForObject("SELECT last_number FROM saas_invoice_counters WHERE invoice_year = 0 FOR UPDATE", Map.of(), Long.class);
		var parameters = Map.of("year", year);
		if (jdbc.update("UPDATE saas_invoice_counters SET last_number = last_number + 1 WHERE invoice_year = :year", parameters) == 0) {
			jdbc.update("INSERT INTO saas_invoice_counters (invoice_year, last_number) VALUES (:year, 1)", parameters);
		}
		return jdbc.queryForObject("SELECT last_number FROM saas_invoice_counters WHERE invoice_year = :year", parameters, Long.class);
	}

	@Override
	public List<SaasInvoice> findInvoices(UUID subscriptionId) {
		return findInvoices(List.of(subscriptionId)).getOrDefault(subscriptionId, List.of());
	}

	@Override
	public Map<UUID, List<SaasInvoice>> findInvoices(Collection<UUID> subscriptionIds) {
		if (subscriptionIds.isEmpty()) {
			return Map.of();
		}
		var parameters = Map.of("ids", subscriptionIds);
		Map<UUID, List<SaasPayment>> payments = new HashMap<>();
		jdbc.query("""
			SELECT p.*, r.reversed_at, r.reason AS reversal_reason FROM saas_payments p
			JOIN saas_invoices i ON i.id = p.invoice_id
			LEFT JOIN saas_payment_reversals r ON r.payment_id = p.id
			WHERE i.subscription_id IN (:ids) ORDER BY p.entry_order
			""", parameters, rs -> {
			payments.computeIfAbsent(uuid(rs, "invoice_id"), ignored -> new ArrayList<>()).add(payment(rs));
		});
		Map<UUID, List<SaasInvoice>> invoices = new HashMap<>();
		jdbc.query("""
			SELECT * FROM saas_invoices WHERE subscription_id IN (:ids)
			ORDER BY period_index DESC, issued_at DESC, invoice_number DESC
			""", parameters, rs -> {
			UUID id = uuid(rs, "id");
			UUID subscriptionId = uuid(rs, "subscription_id");
			invoices.computeIfAbsent(subscriptionId, ignored -> new ArrayList<>()).add(new SaasInvoice(id,
				rs.getString("invoice_number"), subscriptionId, rs.getInt("period_index"), date(rs, "period_start"),
				date(rs, "period_end"), rs.getBigDecimal("amount"), rs.getString("currency"), date(rs, "issued_on"),
				date(rs, "due_on"), instant(rs, "cancelled_at"), payments.getOrDefault(id, List.of())));
		});
		return invoices;
	}

	@Override
	public Optional<UUID> findSubscriptionIdByInvoice(UUID invoiceId) {
		return first(jdbc.queryForList("SELECT subscription_id FROM saas_invoices WHERE id = :id", Map.of("id", invoiceId), UUID.class));
	}

	@Override
	public Optional<UUID> findSubscriptionIdByPayment(UUID paymentId) {
		return first(jdbc.queryForList("""
			SELECT i.subscription_id FROM saas_payments p JOIN saas_invoices i ON i.id = p.invoice_id WHERE p.id = :id
			""", Map.of("id", paymentId), UUID.class));
	}

	@Override
	public Optional<SaasPayment> findPaymentByIdempotencyKey(String idempotencyKey) {
		return first(jdbc.query("""
			SELECT p.*, r.reversed_at, r.reason AS reversal_reason FROM saas_payments p
			LEFT JOIN saas_payment_reversals r ON r.payment_id = p.id WHERE p.idempotency_key = :key
			""", Map.of("key", idempotencyKey), (rs, row) -> payment(rs)));
	}

	@Override
	public void insertPayment(SaasPayment payment, String idempotencyKey) {
		jdbc.update("""
			INSERT INTO saas_payments (id, invoice_id, amount, payment_method, reference, paid_on, recorded_by, recorded_at,
				idempotency_key)
			VALUES (:id, :invoice, :amount, :method, :reference, :paid, :actor, :at, :key)
			""", new MapSqlParameterSource("id", payment.id()).addValue("invoice", payment.invoiceId())
			.addValue("amount", payment.amount()).addValue("method", payment.method().name())
			.addValue("reference", payment.reference()).addValue("paid", payment.paidOn())
			.addValue("actor", payment.recordedBy()).addValue("at", utc(payment.recordedAt()))
			.addValue("key", idempotencyKey));
	}

	@Override
	public void insertReversal(UUID paymentId, String reason, String actor, Instant at) {
		jdbc.update("""
			INSERT INTO saas_payment_reversals (payment_id, reason, reversed_by, reversed_at) VALUES (:id, :reason, :actor, :at)
			""", new MapSqlParameterSource("id", paymentId).addValue("reason", reason).addValue("actor", actor)
			.addValue("at", utc(at)));
	}

	@Override
	public void insertEvent(SubscriptionEvent event) {
		jdbc.update("""
			INSERT INTO saas_subscription_events (id, subscription_id, action, from_status, to_status, actor, details, created_at)
			VALUES (:id, :subscription, :action, :from, :to, :actor, :details, :at)
			""", new MapSqlParameterSource("id", event.id()).addValue("subscription", event.subscriptionId())
			.addValue("action", event.action())
			.addValue("from", event.fromStatus() == null ? null : event.fromStatus().name())
			.addValue("to", event.toStatus() == null ? null : event.toStatus().name())
			.addValue("actor", event.actor()).addValue("details", event.details()).addValue("at", utc(event.createdAt())));
	}

	@Override
	public List<SubscriptionEvent> findEvents(UUID subscriptionId) {
		return jdbc.query("SELECT * FROM saas_subscription_events WHERE subscription_id = :id ORDER BY entry_order DESC",
			Map.of("id", subscriptionId), (rs, row) -> new SubscriptionEvent(uuid(rs, "id"), subscriptionId,
				rs.getString("action"), status(rs, "from_status"), status(rs, "to_status"), rs.getString("actor"),
				rs.getString("details"), instant(rs, "created_at")));
	}

	@Override
	public Map<UUID, SubscriptionUsage> findUsage(Collection<UUID> establishmentIds, LocalDate today) {
		if (establishmentIds.isEmpty()) {
			return Map.of();
		}
		Map<UUID, SubscriptionUsage> usage = new HashMap<>();
		jdbc.query("""
			SELECT e.id,
				(SELECT COUNT(DISTINCT n.student_id) %s AND n.establishment_id = e.id) AS students,
				(SELECT COUNT(*) FROM employees m WHERE m.establishment_id = e.id AND m.enabled = TRUE) AS staff,
				(SELECT COUNT(*) FROM campuses c WHERE c.establishment_id = e.id AND c.enabled = TRUE) AS campuses
			FROM establishments e WHERE e.id IN (:ids)
			""".formatted(COUNTED_ENROLLMENT), new MapSqlParameterSource("ids", establishmentIds).addValue("today", today),
			rs -> {
				usage.put(uuid(rs, "id"), new SubscriptionUsage(rs.getLong("students"), rs.getLong("staff"), rs.getLong("campuses")));
			});
		return usage;
	}

	@Override
	public boolean addsActiveStudent(UUID establishmentId, UUID academicYearId, UUID studentId, LocalDate today) {
		return isYearCounted(establishmentId, academicYearId, today)
			&& !exists("SELECT COUNT(*) " + COUNTED_ENROLLMENT + " AND n.establishment_id = :establishment AND n.student_id = :student",
				new MapSqlParameterSource("today", today).addValue("establishment", establishmentId).addValue("student", studentId));
	}

	@Override
	public boolean isYearCounted(UUID establishmentId, UUID academicYearId, LocalDate today) {
		return exists("""
			SELECT COUNT(*) FROM academic_years
			WHERE id = :year AND establishment_id = :establishment AND enabled = TRUE AND ends_on >= :today
			""", new MapSqlParameterSource("year", academicYearId).addValue("establishment", establishmentId).addValue("today", today));
	}

	private boolean exists(String sql, MapSqlParameterSource parameters) {
		Long count = jdbc.queryForObject(sql, parameters, Long.class);
		return count != null && count > 0;
	}

	private static Subscription subscription(ResultSet rs) throws SQLException {
		return new Subscription(uuid(rs, "id"), rs.getLong("entry_order"), uuid(rs, "establishment_id"),
			rs.getString("establishment_name"), uuid(rs, "offer_id"), rs.getString("offer_code"), rs.getString("offer_name"),
			status(rs, "status"), rs.getBigDecimal("price"), rs.getString("currency"),
			BillingPeriod.valueOf(rs.getString("billing_period")), date(rs, "starts_on"), date(rs, "trial_ends_on"),
			rs.getInt("grace_days"), rs.getInt("payment_term_days"), rs.getObject("max_active_students", Integer.class),
			rs.getObject("max_staff", Integer.class), rs.getObject("max_campuses", Integer.class),
			rs.getBoolean("manually_suspended"), rs.getBoolean("access_opened"), rs.getObject("license_id", Long.class),
			rs.getBoolean("license_open"), rs.getString("created_by"), instant(rs, "created_at"));
	}

	private static SaasPayment payment(ResultSet rs) throws SQLException {
		return new SaasPayment(uuid(rs, "id"), uuid(rs, "invoice_id"), rs.getBigDecimal("amount"),
			SaasPaymentMethod.valueOf(rs.getString("payment_method")), rs.getString("reference"), date(rs, "paid_on"),
			rs.getString("recorded_by"), instant(rs, "recorded_at"), instant(rs, "reversed_at"), rs.getString("reversal_reason"));
	}

	private static SubscriptionStatus status(ResultSet rs, String column) throws SQLException {
		String value = rs.getString(column);
		return value == null ? null : SubscriptionStatus.valueOf(value);
	}

	private static UUID uuid(ResultSet rs, String column) throws SQLException {
		return rs.getObject(column, UUID.class);
	}

	private static LocalDate date(ResultSet rs, String column) throws SQLException {
		return rs.getObject(column, LocalDate.class);
	}

	private static Instant instant(ResultSet rs, String column) throws SQLException {
		OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
		return value == null ? null : value.toInstant();
	}

	private static OffsetDateTime utc(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}

	private static <T> Optional<T> first(List<T> values) {
		return values.stream().findFirst();
	}
}
