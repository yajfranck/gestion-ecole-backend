package com.galactique.gestionecole.tuition.infrastructure.persistence;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

import com.galactique.gestionecole.tuition.domain.PaymentPlanTerms;
import com.galactique.gestionecole.tuition.domain.PaymentScheduleRepository;
import com.galactique.gestionecole.tuition.application.TuitionNotFoundException;

import com.galactique.gestionecole.enrollments.application.EnrollmentPaymentStatus;

@Repository
public class JdbcPaymentScheduleRepository implements PaymentScheduleRepository {
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final ObjectMapper json;
    public JdbcPaymentScheduleRepository(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc; this.named = new NamedParameterJdbcTemplate(jdbc); this.json = json;
    }
    private static final int WRITE_BATCH_SIZE = 500;
    private void update(String sql, Object... args) { jdbc.update(sql, sqlValues(args)); }
    private <T> void updateAll(String sql, List<T> items, Function<T, Object[]> args) {
        for (int start = 0; start < items.size(); start += WRITE_BATCH_SIZE) {
            jdbc.batchUpdate(sql, items.subList(start, Math.min(start + WRITE_BATCH_SIZE, items.size())).stream().map(item -> sqlValues(args.apply(item))).toList());
        }
    }
    private static Object[] sqlValues(Object[] args) {
        return Arrays.stream(args).map(value -> value instanceof Instant at ? Timestamp.from(at) : value).toArray();
    }
    private static UUID uuid(ResultSet rs, String column) throws SQLException { return rs.getObject(column, UUID.class); }
    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column); return value == null ? null : value.toInstant();
    }
    private <T> T read(String value, Class<T> type) { return value == null ? null : json.readValue(value, type); }
    private String write(Object value) { return value == null ? null : json.writeValueAsString(value); }
    private static <T> Optional<T> first(List<T> values) { return values.stream().findFirst(); }
    @Override public void lockStudent(UUID school, UUID student) {
        if (jdbc.queryForList("SELECT id FROM students WHERE establishment_id=? AND id=? FOR UPDATE", UUID.class, school, student).isEmpty()) {
            throw new TuitionNotFoundException();
        }
    }
    /** Portées des modèles d'un établissement, lues en une requête pour éviter une lecture par modèle. */
    private Map<UUID, List<UUID>> targets(String table, String column, UUID school) {
        Map<UUID, List<UUID>> result = new HashMap<>();
        jdbc.query("SELECT plan_id," + column + " FROM " + table + " WHERE establishment_id=? ORDER BY " + column,
            rs -> { result.computeIfAbsent(uuid(rs,"plan_id"), key -> new ArrayList<>()).add(uuid(rs,column)); }, school);
        return result;
    }
    private RowMapper<Plan> planMapper(UUID school) {
        var classes = targets("tuition_payment_plan_classes","school_class_id",school);
        var students = targets("tuition_payment_plan_students","student_id",school);
        return (rs, row) -> new Plan(uuid(rs,"id"), uuid(rs,"establishment_id"),
        uuid(rs,"fee_type_id"), uuid(rs,"fee_id"), uuid(rs,"academic_year_id"),
        classes.getOrDefault(uuid(rs,"id"),List.of()), students.getOrDefault(uuid(rs,"id"),List.of()),
        rs.getString("enrollment_type"), rs.getString("name"), rs.getInt("version"), uuid(rs,"replaces_plan_id"),
        rs.getBoolean("is_default"), rs.getBoolean("enabled"), read(rs.getString("terms_json"), PaymentPlanTerms.class),
        instant(rs,"created_at"), rs.getString("created_by"));
    }
    @Override public List<Plan> plans(UUID school) {
        return jdbc.query("SELECT * FROM tuition_payment_plans WHERE establishment_id=? ORDER BY created_at DESC, id", planMapper(school), school);
    }
    @Override public Optional<Plan> plan(UUID school, UUID plan) {
        return first(jdbc.query("SELECT * FROM tuition_payment_plans WHERE establishment_id=? AND id=?", planMapper(school), school, plan));
    }
    @Override public void savePlan(Plan plan) {
        update("INSERT INTO tuition_payment_plans(id,establishment_id,fee_type_id,fee_id,academic_year_id,school_class_id,enrollment_type,name,version,replaces_plan_id,is_default,enabled,terms_json,created_at,created_by) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            plan.id(), plan.establishmentId(), plan.feeTypeId(), plan.feeId(), plan.academicYearId(), plan.schoolClassId(),
            plan.enrollmentType(), plan.name(), plan.version(), plan.replacesPlanId(), plan.defaultPlan(), plan.enabled(),
            write(plan.terms()), plan.createdAt(), plan.createdBy());
        for (UUID id : plan.schoolClassIds()) { update("INSERT INTO tuition_payment_plan_classes(plan_id,establishment_id,school_class_id) VALUES(?,?,?)", plan.id(), plan.establishmentId(), id); }
        for (UUID id : plan.studentIds()) { update("INSERT INTO tuition_payment_plan_students(plan_id,establishment_id,student_id) VALUES(?,?,?)", plan.id(), plan.establishmentId(), id); }
    }
    @Override public void disablePlan(UUID school, UUID plan) {
        update("UPDATE tuition_payment_plans SET enabled=FALSE WHERE establishment_id=? AND id=?", school, plan);
    }
    @Override public Optional<Schedule> schedule(UUID school, UUID student, UUID charge) {
        return first(jdbc.query("SELECT * FROM student_payment_schedules WHERE establishment_id=? AND student_id=? AND charge_id=?",
            (rs, row) -> new Schedule(uuid(rs,"charge_id"), uuid(rs,"establishment_id"), uuid(rs,"student_id"), uuid(rs,"academic_year_id"),
                uuid(rs,"enrollment_id"), uuid(rs,"plan_id"), rs.getBoolean("legacy"), rs.getBigDecimal("gross_amount"),
                rs.getBigDecimal("discount_amount"), rs.getBigDecimal("minimum_at_enrollment"),
                read(rs.getString("terms_snapshot"), PaymentPlanTerms.class), rs.getString("lifecycle"), instant(rs,"created_at"), rs.getString("created_by")), school, student, charge));
    }
    private static final String INSERT_SCHEDULE = "INSERT INTO student_payment_schedules(charge_id,establishment_id,student_id,academic_year_id,enrollment_id,plan_id,legacy,gross_amount,discount_amount,minimum_at_enrollment,terms_snapshot,lifecycle,created_at,created_by) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
    @Override public void saveSchedule(Schedule schedule) { update(INSERT_SCHEDULE, scheduleValues(schedule)); }
    @Override public void saveSchedules(List<Schedule> schedules) { updateAll(INSERT_SCHEDULE, schedules, this::scheduleValues); }
    private Object[] scheduleValues(Schedule schedule) {
        return new Object[] {schedule.chargeId(), schedule.establishmentId(), schedule.studentId(), schedule.academicYearId(), schedule.enrollmentId(),
            schedule.planId(), schedule.legacy(), schedule.grossAmount(), schedule.discountAmount(), schedule.minimumAtEnrollment(),
            write(schedule.terms()), schedule.lifecycle(), schedule.createdAt(), schedule.createdBy()};
    }
    @Override public void updateSchedule(UUID charge, BigDecimal discount, BigDecimal minimum, String lifecycle) {
        update("UPDATE student_payment_schedules SET discount_amount=?,minimum_at_enrollment=?,lifecycle=? WHERE charge_id=?", discount, minimum, lifecycle, charge);
    }
    private static final String CHARGE_SCOPE = "a.establishment_id=:school AND a.charge_id IN (:charges)";
    /**
     * Versements nets par échéance, même calcul que la vue tuition_net_allocations. Le périmètre est répété dans chaque
     * agrégat : PostgreSQL ne fait pas descendre une jointure dans un GROUP BY et relirait toutes les écoles.
     */
    private static String paidByInstallment(String scope) {
        return "(SELECT a.installment_id,SUM(a.amount-COALESCE(r.reversed,0)) AS paid FROM tuition_payment_allocations a"
            + " LEFT JOIN (SELECT v.allocation_id,SUM(v.amount) AS reversed FROM tuition_allocation_reversals v"
            + " JOIN tuition_payment_allocations a ON a.id=v.allocation_id WHERE " + scope + " GROUP BY v.allocation_id) r ON r.allocation_id=a.id"
            + " WHERE " + scope + " GROUP BY a.installment_id)";
    }
    private static String installmentsSql(String scope) {
        return "SELECT i.*,c.currency,c.name AS fee_name,CONCAT(c.student_first_name,' ',c.student_last_name) AS student_name,COALESCE(a.paid,0) AS paid"
            + " FROM student_payment_installments i JOIN student_fee_charges c ON c.id=i.charge_id LEFT JOIN " + paidByInstallment(scope) + " a ON a.installment_id=i.id ";
    }
    private final RowMapper<Installment> installmentMapper = (rs, row) -> new Installment(uuid(rs,"id"), uuid(rs,"charge_id"),
        uuid(rs,"establishment_id"), uuid(rs,"student_id"), rs.getInt("installment_order"), rs.getString("label"),
        rs.getBigDecimal("original_amount"), rs.getBigDecimal("amount"), rs.getBigDecimal("paid"),
        rs.getObject("due_on", LocalDate.class), rs.getObject("grace_ends_on",LocalDate.class), rs.getBoolean("required_at_enrollment"),
        rs.getBoolean("is_deposit"), read(rs.getString("date_rule_json"), PaymentPlanTerms.DateRule.class), rs.getString("lifecycle"),
        rs.getBoolean("deferred"), instant(rs,"settled_at"), instant(rs,"created_at"), rs.getString("currency"), rs.getString("fee_name"), rs.getString("student_name"));
    @Override public List<Installment> installments(UUID school, UUID student, UUID charge) {
        return named.query(installmentsSql(CHARGE_SCOPE + " AND a.student_id=:student")
            + "WHERE i.establishment_id=:school AND i.student_id=:student AND i.charge_id IN (:charges) ORDER BY i.installment_order,i.created_at,i.id",
            new MapSqlParameterSource("school", school).addValue("student", student).addValue("charges", List.of(charge)), installmentMapper);
    }
    private void eachCharge(String sql, UUID school, Collection<UUID> charges, Map<String, Object> extra, RowCallbackHandler handler) {
        for (var ids : IdBatches.of(charges)) {
            named.query(sql, new MapSqlParameterSource(extra).addValue("school", school).addValue("charges", ids), handler);
        }
    }
    @Override public Map<UUID, BigDecimal> paidByCharge(UUID school, Collection<UUID> charges) {
        Map<UUID, BigDecimal> result = new HashMap<>();
        eachCharge("""
            SELECT p.charge_id,SUM(p.amount-COALESCE(r.reversed,0)) AS paid FROM tuition_payments p
            LEFT JOIN (SELECT payment_id,SUM(amount) AS reversed FROM tuition_payment_reversals
                WHERE establishment_id=:school AND charge_id IN (:charges) GROUP BY payment_id) r ON r.payment_id=p.id
            WHERE p.establishment_id=:school AND p.charge_id IN (:charges) GROUP BY p.charge_id
            """,
            school, charges, Map.of(), rs -> { result.put(uuid(rs,"charge_id"), rs.getBigDecimal("paid")); });
        return result;
    }
    @Override public Map<UUID, String> lifecycleByCharge(UUID school, Collection<UUID> charges) {
        Map<UUID, String> result = new HashMap<>();
        eachCharge("SELECT charge_id,lifecycle FROM student_payment_schedules WHERE establishment_id=:school AND charge_id IN (:charges)",
            school, charges, Map.of(), rs -> { result.put(uuid(rs,"charge_id"), rs.getString("lifecycle")); });
        return result;
    }
    @Override public Map<UUID, List<Installment>> installmentsByCharge(UUID school, Collection<UUID> charges) {
        Map<UUID, List<Installment>> result = new HashMap<>();
        eachCharge(installmentsSql(CHARGE_SCOPE) + "WHERE i.establishment_id=:school AND i.charge_id IN (:charges) ORDER BY i.installment_order,i.created_at,i.id",
            school, charges, Map.of(), rs -> { result.computeIfAbsent(uuid(rs,"charge_id"), key -> new ArrayList<>()).add(installmentMapper.mapRow(rs, 0)); });
        return result;
    }
    /** Même règle que {@link Installment#overdue(LocalDate)}. */
    @Override public Map<UUID, DueState> dueStates(UUID school, Collection<UUID> charges, LocalDate today) {
        Map<UUID, DueState> result = new HashMap<>();
        eachCharge("SELECT i.charge_id,SUM(CASE WHEN i.grace_ends_on<:today THEN i.amount-COALESCE(a.paid,0) ELSE 0 END) AS overdue,MIN(i.due_on) AS next_due"
            + " FROM student_payment_installments i LEFT JOIN " + paidByInstallment(CHARGE_SCOPE) + " a ON a.installment_id=i.id"
            + " WHERE i.establishment_id=:school AND i.charge_id IN (:charges) AND i.lifecycle='ACTIVE' AND i.amount>COALESCE(a.paid,0) GROUP BY i.charge_id",
            school, charges, Map.of("today", today), rs -> { result.put(uuid(rs,"charge_id"), new DueState(rs.getBigDecimal("overdue"), rs.getObject("next_due", LocalDate.class))); });
        return result;
    }
    @Override public Map<UUID, BigDecimal> reversedByPayment(UUID school, Collection<UUID> charges) {
        Map<UUID, BigDecimal> result = new HashMap<>();
        eachCharge("SELECT payment_id,SUM(amount) AS reversed FROM tuition_payment_reversals WHERE establishment_id=:school AND charge_id IN (:charges) GROUP BY payment_id",
            school, charges, Map.of(), rs -> { result.put(uuid(rs,"payment_id"), rs.getBigDecimal("reversed")); });
        return result;
    }
    /** L'annulation d'une inscription trace une opération par créance qu'elle ferme : une créance annulée à la main n'en a pas. */
    @Override public Set<UUID> closedByEnrollmentCancellation(UUID school, Collection<UUID> charges) {
        Set<UUID> result = new HashSet<>();
        eachCharge("""
            SELECT DISTINCT s.charge_id FROM student_payment_schedules s
            JOIN enrollments e ON e.student_id=s.student_id AND e.establishment_id=s.establishment_id
                AND e.academic_year_id=s.academic_year_id AND e.status='CANCELLED' AND (s.enrollment_id IS NULL OR s.enrollment_id=e.id)
            JOIN tuition_financial_operations o ON o.establishment_id=s.establishment_id
                AND o.idempotency_key=CONCAT('cancel-',CAST(e.id AS VARCHAR(36)),'-',CAST(s.charge_id AS VARCHAR(36)))
            WHERE s.establishment_id=:school AND s.charge_id IN (:charges) AND s.lifecycle='CANCELLED'
            """, school, charges, Map.of(), rs -> { result.add(uuid(rs,"charge_id")); });
        return result;
    }
    @Override public void reopenSchedule(Schedule schedule) {
        update("UPDATE student_payment_schedules SET enrollment_id=?,plan_id=?,legacy=?,gross_amount=?,discount_amount=?,minimum_at_enrollment=?,terms_snapshot=?,lifecycle=?,created_at=?,created_by=? WHERE charge_id=?",
            schedule.enrollmentId(), schedule.planId(), schedule.legacy(), schedule.grossAmount(), schedule.discountAmount(), schedule.minimumAtEnrollment(),
            write(schedule.terms()), schedule.lifecycle(), schedule.createdAt(), schedule.createdBy(), schedule.chargeId());
    }
    @Override public Map<UUID, EnrollmentPaymentStatus> paymentStatuses(UUID school, UUID year) {
        Map<UUID, EnrollmentPaymentStatus> result = new HashMap<>();
        jdbc.query("""
            SELECT c.student_id,SUM(CASE WHEN c.amount>COALESCE(p.paid,0) THEN 1 ELSE 0 END) AS open_charges,SUM(COALESCE(p.paid,0)) AS paid
            FROM student_fee_charges c LEFT JOIN (SELECT charge_id,SUM(net_amount) AS paid FROM tuition_net_payments
                WHERE establishment_id=? GROUP BY charge_id) p ON p.charge_id=c.id
            WHERE c.establishment_id=? AND c.academic_year_id=? GROUP BY c.student_id
            """, rs -> { result.put(uuid(rs,"student_id"), rs.getLong("open_charges")==0 ? EnrollmentPaymentStatus.PAID
                : rs.getBigDecimal("paid").signum()>0 ? EnrollmentPaymentStatus.PARTIALLY_PAID : EnrollmentPaymentStatus.UNPAID); }, school, school, year);
        return result;
    }
    @Override public List<Installment> installments(UUID school, UUID year, Filter filter) {
        var parameters = new MapSqlParameterSource().addValue("school", school).addValue("year", year);
        StringBuilder where = new StringBuilder(" WHERE i.establishment_id=:school AND c.academic_year_id=:year");
        if (filter.studentId()!=null) { where.append(" AND i.student_id=:student"); parameters.addValue("student",filter.studentId()); }
        if (filter.schoolClassId()!=null) { where.append(" AND EXISTS(SELECT 1 FROM enrollments e WHERE e.student_id=i.student_id AND e.establishment_id=i.establishment_id AND e.academic_year_id=c.academic_year_id AND e.school_class_id=:class)"); parameters.addValue("class",filter.schoolClassId()); }
        if (filter.feeTypeId()!=null) { where.append(" AND f.fee_type_id=:type"); parameters.addValue("type",filter.feeTypeId()); }
        if (filter.from()!=null) { where.append(" AND i.due_on>=:from"); parameters.addValue("from",filter.from()); }
        if (filter.to()!=null) { where.append(" AND i.due_on<=:to"); parameters.addValue("to",filter.to()); }
        if (filter.status()!=null && !filter.status().equals("OVERDUE")) {
            String expression = switch(filter.status()) {
                case "CANCELLED" -> "i.lifecycle IN ('CANCELLED','RESCHEDULED')";
                case "WAIVED" -> "i.lifecycle='WAIVED'";
                case "PAID" -> "i.lifecycle='ACTIVE' AND i.amount=COALESCE(a.paid,0)";
                case "PARTIALLY_PAID" -> "i.lifecycle='ACTIVE' AND COALESCE(a.paid,0)>0 AND i.amount>COALESCE(a.paid,0)";
                case "PENDING" -> "i.lifecycle='ACTIVE' AND COALESCE(a.paid,0)=0 AND i.amount>0";
                default -> throw new IllegalArgumentException("Unsupported installment status");
            };
            where.append(" AND (").append(expression).append(")");
        }
        if(filter.overdueOnly() || "OVERDUE".equals(filter.status())) {
            where.append(" AND i.lifecycle='ACTIVE' AND i.amount>COALESCE(a.paid,0) AND i.grace_ends_on<:asOf");
            parameters.addValue("asOf",filter.asOf());
        }
        parameters.addValue("limit", filter.size()).addValue("offset", (long)filter.page()*filter.size());
        String scope = "a.establishment_id=:school AND a.charge_id IN (SELECT s.id FROM student_fee_charges s WHERE s.establishment_id=:school AND s.academic_year_id=:year)"
            + (filter.studentId()==null ? "" : " AND a.student_id=:student");
        return named.query(installmentsSql(scope) + "JOIN tuition_fee_definitions f ON f.id=c.fee_id"
            + where + " ORDER BY i.due_on NULLS LAST,i.id LIMIT :limit OFFSET :offset", parameters, installmentMapper);
    }
    private static final String INSERT_INSTALLMENT = "INSERT INTO student_payment_installments(id,charge_id,establishment_id,student_id,installment_order,label,original_amount,amount,due_on,grace_ends_on,required_at_enrollment,is_deposit,date_rule_json,lifecycle,deferred,settled_at,created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
    @Override public void saveInstallment(Installment installment) { update(INSERT_INSTALLMENT, installmentValues(installment)); }
    @Override public void saveInstallments(List<Installment> installments) { updateAll(INSERT_INSTALLMENT, installments, this::installmentValues); }
    private Object[] installmentValues(Installment i) {
        return new Object[] {i.id(),i.chargeId(),i.establishmentId(),i.studentId(),i.order(),i.label(),i.originalAmount(),i.amount(),i.dueOn(),i.graceEndsOn(),i.requiredAtEnrollment(),i.deposit(),write(i.dateRule()),i.lifecycle(),i.deferred(),i.settledAt(),i.createdAt()};
    }
    @Override public void updateInstallment(UUID id, BigDecimal amount, LocalDate due, LocalDate grace, String lifecycle, boolean deferred, Instant settledAt) {
        update("UPDATE student_payment_installments SET amount=?,due_on=?,grace_ends_on=?,lifecycle=?,deferred=?,settled_at=? WHERE id=?",amount,due,grace,lifecycle,deferred,settledAt,id);
    }
    @Override public void allocate(Allocation a) {
        update("INSERT INTO tuition_payment_allocations(id,payment_id,installment_id,charge_id,establishment_id,student_id,amount,created_at) VALUES(?,?,?,?,?,?,?,?)",a.id(),a.paymentId(),a.installmentId(),a.chargeId(),a.establishmentId(),a.studentId(),a.amount(),a.createdAt());
    }
    @Override public List<Allocation> allocations(UUID school, UUID payment) {
        return jdbc.query("""
            SELECT a.*,COALESCE((SELECT SUM(v.amount) FROM tuition_allocation_reversals v WHERE v.allocation_id=a.id),0) AS reversed
            FROM tuition_payment_allocations a WHERE a.establishment_id=? AND a.payment_id=? ORDER BY a.created_at DESC,a.id DESC
            """,(rs,row)->new Allocation(uuid(rs,"id"),uuid(rs,"payment_id"),uuid(rs,"installment_id"),uuid(rs,"charge_id"),uuid(rs,"establishment_id"),uuid(rs,"student_id"),rs.getBigDecimal("amount"),rs.getBigDecimal("reversed"),instant(rs,"created_at")),school,payment);
    }
    @Override public void saveReversal(Reversal r) {
        update("INSERT INTO tuition_payment_reversals(id,payment_id,charge_id,establishment_id,student_id,amount,kind,reason,created_by,created_at) VALUES(?,?,?,?,?,?,?,?,?,?)",r.id(),r.paymentId(),r.chargeId(),r.establishmentId(),r.studentId(),r.amount(),r.kind(),r.reason(),r.createdBy(),r.createdAt());
    }
    @Override public void reverseAllocation(UUID reversal, UUID allocation, BigDecimal amount) {
        update("INSERT INTO tuition_allocation_reversals(id,reversal_id,allocation_id,amount) VALUES(?,?,?,?)",UUID.randomUUID(),reversal,allocation,amount);
    }
    @Override public List<Reversal> reversals(UUID school, UUID student) {
        return jdbc.query("SELECT * FROM tuition_payment_reversals WHERE establishment_id=? AND student_id=? ORDER BY created_at,id",(rs,row)->new Reversal(uuid(rs,"id"),uuid(rs,"payment_id"),uuid(rs,"charge_id"),uuid(rs,"establishment_id"),uuid(rs,"student_id"),rs.getBigDecimal("amount"),rs.getString("kind"),rs.getString("reason"),rs.getString("created_by"),instant(rs,"created_at")),school,student);
    }
    private static final String INSERT_EVENT = "INSERT INTO tuition_financial_events(id,charge_id,establishment_id,student_id,kind,reason,before_json,after_json,created_by,created_at) VALUES(?,?,?,?,?,?,?,?,?,?)";
    @Override public void event(UUID school, UUID student, Event event) { update(INSERT_EVENT, eventValues(school, student, event)); }
    @Override public void events(UUID school, List<StudentEvent> events) { updateAll(INSERT_EVENT, events, item -> eventValues(school, item.studentId(), item.event())); }
    private static Object[] eventValues(UUID school, UUID student, Event e) {
        return new Object[] {e.id(),e.chargeId(),school,student,e.kind(),e.reason(),e.beforeJson(),e.afterJson(),e.createdBy(),e.createdAt()};
    }
    @Override public List<Event> events(UUID school, UUID student, UUID charge) {
        return jdbc.query("SELECT * FROM tuition_financial_events WHERE establishment_id=? AND student_id=? AND charge_id=? ORDER BY created_at,id",(rs,row)->new Event(uuid(rs,"id"),uuid(rs,"charge_id"),rs.getString("kind"),rs.getString("reason"),rs.getString("before_json"),rs.getString("after_json"),rs.getString("created_by"),instant(rs,"created_at")),school,student,charge);
    }
    @Override public Optional<Operation> operation(UUID school, String key) {
        return first(jdbc.query("SELECT * FROM tuition_financial_operations WHERE establishment_id=? AND idempotency_key=?",(rs,row)->new Operation(uuid(rs,"student_id"),rs.getString("request_hash"),rs.getString("response_json")),school,key));
    }
    @Override public void operation(UUID id, UUID school, UUID student, String key, String hash, String response, String kind, Instant at) {
        update("INSERT INTO tuition_financial_operations(id,establishment_id,student_id,idempotency_key,request_hash,response_json,kind,created_at) VALUES(?,?,?,?,?,?,?,?)",id,school,student,key,hash,response,kind,at);
    }
    @Override public List<Credit> credits(UUID school, UUID student) {
        return jdbc.query("SELECT * FROM tuition_credit_entries WHERE establishment_id=? AND student_id=? ORDER BY created_at,id",(rs,row)->new Credit(uuid(rs,"id"),uuid(rs,"establishment_id"),uuid(rs,"student_id"),rs.getString("currency"),rs.getBigDecimal("amount"),rs.getString("kind"),rs.getString("receipt_number"),rs.getString("reason"),rs.getString("created_by"),instant(rs,"created_at")),school,student);
    }
    @Override public void credit(Credit c) {
        update("INSERT INTO tuition_credit_entries(id,establishment_id,student_id,currency,amount,kind,receipt_number,reason,created_by,created_at) VALUES(?,?,?,?,?,?,?,?,?,?)",c.id(),c.establishmentId(),c.studentId(),c.currency(),c.amount(),c.kind(),c.receiptNumber(),c.reason(),c.createdBy(),c.createdAt());
    }
    @Override public void creditPaymentMethod(UUID creditId, String paymentMethodCode) {
        update("UPDATE tuition_credit_entries SET payment_method_code=? WHERE id=?",paymentMethodCode,creditId);
    }
    @Override public boolean renewal(UUID school, UUID student, UUID currentEnrollment, UUID year) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM enrollments WHERE establishment_id=? AND student_id=? AND id<>? AND NOT (status='CANCELLED' AND academic_year_id=?)",Long.class,school,student,currentEnrollment,year)>0;
    }
    /** Une seule inscription active par année : toute inscription d'une autre année fait de l'élève un ancien, comme dans {@link #renewal}. */
    @Override public Set<UUID> renewedStudents(UUID school, UUID year, Collection<UUID> students) {
        Set<UUID> result = new HashSet<>();
        for (var ids : IdBatches.of(students)) {
            result.addAll(named.queryForList("SELECT DISTINCT student_id FROM enrollments WHERE establishment_id=:school AND academic_year_id<>:year AND student_id IN (:students)",
                new MapSqlParameterSource("school", school).addValue("year", year).addValue("students", ids), UUID.class));
        }
        return result;
    }
    @Override public ReminderSettings reminderSettings(UUID school) {
        return first(jdbc.query("SELECT * FROM tuition_reminder_settings WHERE establishment_id=?",settingsMapper,school))
            .orElse(new ReminderSettings(school,true,7,7,"UTC"));
    }
    private final RowMapper<ReminderSettings> settingsMapper=(rs,row)->new ReminderSettings(uuid(rs,"establishment_id"),rs.getBoolean("enabled"),rs.getInt("days_before"),rs.getInt("repeat_days"),rs.getString("zone_id"));
    @Override public List<UUID> schoolsToRemind() {
        return jdbc.queryForList("SELECT e.id FROM establishments e LEFT JOIN tuition_reminder_settings s ON s.establishment_id=e.id WHERE e.enabled=TRUE AND COALESCE(s.enabled,TRUE)=TRUE",UUID.class);
    }
    @Override public void saveReminderSettings(ReminderSettings s,String actor,Instant at) {
        if (jdbc.queryForObject("SELECT COUNT(*) FROM tuition_reminder_settings WHERE establishment_id=?",Integer.class,s.establishmentId())==0) {
            update("INSERT INTO tuition_reminder_settings(establishment_id,enabled,days_before,repeat_days,zone_id,updated_by,updated_at) VALUES(?,?,?,?,?,?,?)",s.establishmentId(),s.enabled(),s.daysBefore(),s.repeatDays(),s.zoneId(),actor,at);
        } else { update("UPDATE tuition_reminder_settings SET enabled=?,days_before=?,repeat_days=?,zone_id=?,updated_by=?,updated_at=? WHERE establishment_id=?",s.enabled(),s.daysBefore(),s.repeatDays(),s.zoneId(),actor,at,s.establishmentId()); }
    }
    @Override public void notification(Notification n) {
        update("INSERT INTO tuition_payment_notifications(id,installment_id,establishment_id,student_id,kind,notification_date,message,created_at) SELECT ?,?,?,?,?,?,?,? WHERE NOT EXISTS(SELECT 1 FROM tuition_payment_notifications WHERE installment_id=? AND kind=? AND notification_date=?)",n.id(),n.installmentId(),n.establishmentId(),n.studentId(),n.kind(),n.notificationDate(),n.message(),n.createdAt(),n.installmentId(),n.kind(),n.notificationDate());
    }
    private final RowMapper<Notification> notificationMapper=(rs,row)->new Notification(uuid(rs,"id"),uuid(rs,"installment_id"),uuid(rs,"establishment_id"),uuid(rs,"student_id"),rs.getString("student_name"),rs.getString("kind"),rs.getObject("notification_date",LocalDate.class),rs.getString("message"),instant(rs,"created_at"));
    @Override public List<Notification> notifications(UUID school,int page,int size) {
        return jdbc.query("SELECT n.*,CONCAT(st.first_name,' ',st.last_name) AS student_name FROM tuition_payment_notifications n JOIN students st ON st.id=n.student_id WHERE n.establishment_id=? ORDER BY n.created_at DESC,n.id LIMIT ? OFFSET ?",notificationMapper,school,size,(long)page*size);
    }
    @Override public List<UUID> guardianSchools(String username) {
        return jdbc.queryForList("""
            SELECT DISTINCT s.establishment_id FROM guardian_student_links l JOIN guardians g ON g.id=l.guardian_id
                JOIN security_user_accounts u ON u.id=g.user_account_id JOIN students s ON s.id=l.student_id
                JOIN establishments e ON e.id=s.establishment_id
            WHERE u.username=? AND g.enabled=TRUE AND s.enabled=TRUE AND e.enabled=TRUE
            """,UUID.class,username);
    }
    @Override public List<Notification> guardianNotifications(String username,Collection<UUID> schools,UUID student,int page,int size) {
        if (schools.isEmpty()) { return List.of(); }
        return named.query("""
            SELECT n.*,CONCAT(st.first_name,' ',st.last_name) AS student_name FROM tuition_payment_notifications n JOIN students st ON st.id=n.student_id
            WHERE n.establishment_id IN (:schools)
            """+(student==null?"":" AND n.student_id=:student ")+"""
             AND EXISTS(SELECT 1 FROM guardian_student_links l JOIN guardians g ON g.id=l.guardian_id
                JOIN security_user_accounts u ON u.id=g.user_account_id JOIN students s ON s.id=l.student_id
                JOIN establishments e ON e.id=s.establishment_id
                WHERE l.student_id=n.student_id AND s.establishment_id=n.establishment_id
                AND u.username=:username AND g.enabled=TRUE AND s.enabled=TRUE AND e.enabled=TRUE)
            ORDER BY n.created_at DESC,n.id LIMIT :size OFFSET :offset
            """,new MapSqlParameterSource("schools",schools).addValue("username",username).addValue("student",student).addValue("size",size).addValue("offset",(long)page*size),notificationMapper);
    }
}
