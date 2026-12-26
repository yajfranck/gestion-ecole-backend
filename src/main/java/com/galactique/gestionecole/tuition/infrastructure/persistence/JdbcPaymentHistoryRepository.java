package com.galactique.gestionecole.tuition.infrastructure.persistence;

import com.galactique.gestionecole.shared.ResultPage;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.galactique.gestionecole.tuition.domain.PaymentHistoryRepository;

@Repository
public class JdbcPaymentHistoryRepository implements PaymentHistoryRepository {
    /** Une seule inscription par élève : l'active, à défaut la dernière annulée, pour ne pas dupliquer les versements. */
    private static final String SOURCE = """
         FROM tuition_net_payments p
         JOIN tuition_payments d ON d.id=p.id
         JOIN student_fee_charges c ON c.id=p.charge_id AND c.establishment_id=p.establishment_id
         JOIN students s ON s.id=p.student_id AND s.establishment_id=p.establishment_id
         JOIN tuition_fee_definitions f ON f.id=c.fee_id AND f.establishment_id=c.establishment_id
         LEFT JOIN tuition_fee_types t ON t.id=f.fee_type_id AND t.establishment_id=f.establishment_id
         LEFT JOIN (SELECT n.student_id,n.school_class_id,ROW_NUMBER() OVER(PARTITION BY n.student_id
                ORDER BY CASE WHEN n.status='ACTIVE' THEN 0 ELSE 1 END,n.created_at DESC,n.id) AS latest
            FROM enrollments n WHERE n.establishment_id=:school AND n.academic_year_id=:year) e ON e.student_id=p.student_id AND e.latest=1
         LEFT JOIN school_classes k ON k.id=e.school_class_id AND k.establishment_id=p.establishment_id
        """;
    private final NamedParameterJdbcTemplate jdbc;

    public JdbcPaymentHistoryRepository(NamedParameterJdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override public List<Entry> findPage(Query query) {
        var parameters = parameters(query).addValue("limit", query.size()).addValue("offset", (long) query.page() * query.size());
        return jdbc.query("""
            SELECT p.id,p.receipt_number,p.student_id,s.student_number,s.first_name,s.last_name,e.school_class_id,k.name AS class_name,
                p.charge_id,c.fee_id,c.name AS fee_name,t.name AS fee_type_name,p.amount,p.amount-p.net_amount AS reversed,p.currency,
                p.payment_method_code,p.payment_method_name,p.reference,p.received_at,p.recorded_by,d.description
            """ + SOURCE + where(query) + " ORDER BY p.received_at DESC,p.id LIMIT :limit OFFSET :offset", parameters, (rs, row) -> new Entry(
                rs.getObject("id", UUID.class), rs.getString("receipt_number"), rs.getObject("student_id", UUID.class),
                rs.getString("student_number"), rs.getString("first_name"), rs.getString("last_name"),
                rs.getObject("school_class_id", UUID.class), rs.getString("class_name"), rs.getObject("charge_id", UUID.class),
                rs.getObject("fee_id", UUID.class), rs.getString("fee_name"), rs.getString("fee_type_name"),
                rs.getBigDecimal("amount"), rs.getBigDecimal("reversed"), rs.getString("currency"),
                rs.getString("payment_method_code"), rs.getString("payment_method_name"), rs.getString("reference"),
                rs.getTimestamp("received_at").toInstant(), rs.getString("recorded_by"), rs.getString("description")));
    }

    @Override public List<CurrencyTotal> totals(Query query) {
        return jdbc.query("SELECT p.currency,COUNT(*) AS payments,SUM(p.amount) AS received,SUM(p.amount-p.net_amount) AS reversed"
            + SOURCE + where(query) + " GROUP BY p.currency ORDER BY p.currency", parameters(query), (rs, row) ->
                new CurrencyTotal(rs.getString("currency"), rs.getLong("payments"), rs.getBigDecimal("received"), rs.getBigDecimal("reversed")));
    }

    private static String where(Query query) {
        return " WHERE p.establishment_id=:school AND c.academic_year_id=:year"
            + (query.schoolClassId() == null ? "" : " AND e.school_class_id=:class")
            + (query.feeTypeId() == null ? "" : " AND f.fee_type_id=:feeType")
            + (query.from() == null ? "" : " AND p.received_at>=:from")
            + (query.until() == null ? "" : " AND p.received_at<:until")
            + (query.search() == null ? "" : " AND (" + ResultPage.FOLD + "CONCAT(s.first_name,' ',s.last_name)" + ResultPage.UNFOLD + " LIKE :search ESCAPE '!'"
                + " OR " + ResultPage.FOLD + "CONCAT(s.last_name,' ',s.first_name)" + ResultPage.UNFOLD + " LIKE :search ESCAPE '!'"
                + " OR LOWER(s.student_number) LIKE :search ESCAPE '!' OR LOWER(p.receipt_number) LIKE :search ESCAPE '!')");
    }

    private static MapSqlParameterSource parameters(Query query) {
        var parameters = new MapSqlParameterSource("school", query.establishmentId()).addValue("year", query.academicYearId());
        if (query.schoolClassId() != null) { parameters.addValue("class", query.schoolClassId()); }
        if (query.feeTypeId() != null) { parameters.addValue("feeType", query.feeTypeId()); }
        if (query.from() != null) { parameters.addValue("from", Timestamp.from(query.from())); }
        if (query.until() != null) { parameters.addValue("until", Timestamp.from(query.until())); }
        if (query.search() != null) {
            // Les jokers saisis sont recherchés littéralement.
            parameters.addValue("search", ResultPage.pattern(query.search()));
        }
        return parameters;
    }
}
