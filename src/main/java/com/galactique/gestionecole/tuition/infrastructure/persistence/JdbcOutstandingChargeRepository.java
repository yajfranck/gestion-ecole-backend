package com.galactique.gestionecole.tuition.infrastructure.persistence;

import com.galactique.gestionecole.shared.ResultPage;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.galactique.gestionecole.tuition.domain.OutstandingChargeRepository;
import com.galactique.gestionecole.tuition.domain.StudentFeeCharge;

@Repository
public class JdbcOutstandingChargeRepository implements OutstandingChargeRepository {
    private static final String PAID = "COALESCE(p.paid,0)";
    /** Mêmes règles que les soldes unitaires : versements nets de remboursements, retard après le délai de grâce. */
    private static final String SOURCE = """
         FROM student_fee_charges c
         LEFT JOIN (SELECT charge_id, SUM(net_amount) AS paid FROM tuition_net_payments
            WHERE establishment_id=:school GROUP BY charge_id) p ON p.charge_id=c.id
         LEFT JOIN (SELECT i.charge_id, SUM(CASE WHEN i.grace_ends_on<:today THEN i.amount-COALESCE(a.paid,0) ELSE 0 END) AS remaining,
                MIN(i.due_on) AS next_due FROM student_payment_installments i
            LEFT JOIN (SELECT installment_id, SUM(net_amount) AS paid FROM tuition_net_allocations
                WHERE establishment_id=:school GROUP BY installment_id) a ON a.installment_id=i.id
            WHERE i.establishment_id=:school AND i.lifecycle='ACTIVE' AND i.amount>COALESCE(a.paid,0) GROUP BY i.charge_id) o ON o.charge_id=c.id
        """;
    private final NamedParameterJdbcTemplate jdbc;

    public JdbcOutstandingChargeRepository(NamedParameterJdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override public List<StudentFeeCharge> findPage(Query query) {
        var parameters = parameters(query).addValue("limit", query.size()).addValue("offset", (long) query.page() * query.size());
        // Un type de frais désactivé passe après tous les autres, comme dans PaymentOrderService.priority.
        String types = query.byPaymentOrder() ? """
             JOIN tuition_fee_definitions f ON f.id=c.fee_id
             LEFT JOIN tuition_fee_types t ON t.id=f.fee_type_id AND t.establishment_id=c.establishment_id AND t.enabled=TRUE
            """ : "";
        String order = " ORDER BY " + (query.byPaymentOrder() ? "COALESCE(t.payment_priority," + Integer.MAX_VALUE + ")," : "")
            + "COALESCE(o.next_due,c.due_date),c.id LIMIT :limit OFFSET :offset";
        return jdbc.query("SELECT c.*" + SOURCE + types + where(query) + order, parameters, (rs, row) -> new StudentFeeCharge(
            rs.getObject("id", UUID.class), rs.getObject("fee_id", UUID.class), rs.getObject("establishment_id", UUID.class),
            rs.getObject("academic_year_id", UUID.class), rs.getObject("student_id", UUID.class), rs.getString("student_number"),
            rs.getString("student_first_name"), rs.getString("student_last_name"), rs.getString("name"),
            rs.getBigDecimal("amount"), rs.getString("currency"), rs.getObject("due_date", LocalDate.class),
            rs.getTimestamp("created_at").toInstant()));
    }

    @Override public List<CurrencyTotal> totals(Query query) {
        return jdbc.query("SELECT c.currency, COUNT(*) AS charges, SUM(c.amount-" + PAID + ") AS balance, SUM(COALESCE(o.remaining,0)) AS overdue"
            + SOURCE + where(query) + " GROUP BY c.currency ORDER BY c.currency", parameters(query), (rs, row) ->
                new CurrencyTotal(rs.getString("currency"), rs.getLong("charges"), rs.getBigDecimal("balance"), rs.getBigDecimal("overdue")));
    }

    private static String where(Query query) {
        return " WHERE c.establishment_id=:school AND c.academic_year_id=:year AND c.amount>" + PAID
            + (query.dueStatus() == null ? "" : query.dueStatus() == DueStatus.OVERDUE ? " AND COALESCE(o.remaining,0)>0" : " AND COALESCE(o.remaining,0)=0")
            + (query.feeTypeId() == null ? "" : " AND EXISTS(SELECT 1 FROM tuition_fee_definitions d WHERE d.id=c.fee_id"
                + " AND d.establishment_id=c.establishment_id AND d.fee_type_id=:feeType)")
            + (query.schoolClassId() == null ? "" : " AND EXISTS(SELECT 1 FROM enrollments e WHERE e.student_id=c.student_id"
                + " AND e.establishment_id=c.establishment_id AND e.academic_year_id=c.academic_year_id"
                + " AND e.school_class_id=:class AND e.status<>'CANCELLED')")
            + (query.search() == null ? "" : " AND (" + ResultPage.FOLD + "CONCAT(c.student_first_name,' ',c.student_last_name)" + ResultPage.UNFOLD + " LIKE :search ESCAPE '!'"
                + " OR " + ResultPage.FOLD + "CONCAT(c.student_last_name,' ',c.student_first_name)" + ResultPage.UNFOLD + " LIKE :search ESCAPE '!'"
                + " OR LOWER(c.student_number) LIKE :search ESCAPE '!')");
    }

    private static MapSqlParameterSource parameters(Query query) {
        var parameters = new MapSqlParameterSource("school", query.establishmentId())
            .addValue("year", query.academicYearId()).addValue("today", query.today());
        if (query.schoolClassId() != null) { parameters.addValue("class", query.schoolClassId()); }
        if (query.feeTypeId() != null) { parameters.addValue("feeType", query.feeTypeId()); }
        if (query.search() != null) {
            // Les jokers saisis sont recherchés littéralement.
            parameters.addValue("search", ResultPage.pattern(query.search()));
        }
        return parameters;
    }
}
