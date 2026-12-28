package com.galactique.gestionecole.tuition.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

import com.galactique.gestionecole.security.domain.DelegatedPermissionSource;
import com.galactique.gestionecole.shared.ResultPage;
import com.galactique.gestionecole.tuition.domain.PaymentChange;
import com.galactique.gestionecole.tuition.domain.PaymentChange.*;
import com.galactique.gestionecole.tuition.domain.PaymentChangeRepository;

@Repository
public class JdbcPaymentChangeRepository implements PaymentChangeRepository,DelegatedPermissionSource {
    private static final Set<String> DELEGATED=Set.of("can_payment_change_read","can_payment_change_review");
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final ObjectMapper json;
    public JdbcPaymentChangeRepository(JdbcTemplate jdbc,ObjectMapper json) { this.jdbc=jdbc;this.named=new NamedParameterJdbcTemplate(jdbc);this.json=json; }

    private static Instant instant(ResultSet rs,String column) throws SQLException {
        Timestamp value=rs.getTimestamp(column);return value==null?null:value.toInstant();
    }
    private PaymentChange map(ResultSet rs,int row) throws SQLException {
        return new PaymentChange(rs.getObject("id",UUID.class),rs.getObject("establishment_id",UUID.class),Kind.valueOf(rs.getString("kind")),
            Status.valueOf(rs.getString("status")),rs.getString("target_key"),rs.getString("idempotency_key"),rs.getString("title"),
            List.of(json.readValue(rs.getString("details_json"),Detail[].class)),rs.getString("payload_json"),rs.getString("reason"),
            rs.getString("requested_by"),instant(rs,"requested_at"),rs.getString("reviewed_by"),instant(rs,"reviewed_at"),
            rs.getString("review_comment"),rs.getObject("result_id",UUID.class));
    }
    @Override public void add(PaymentChange c) {
        jdbc.update("INSERT INTO payment_change_requests(id,establishment_id,kind,status,target_key,idempotency_key,title,details_json,payload_json,reason,requested_by,requested_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",
            c.id(),c.establishmentId(),c.kind().name(),c.status().name(),c.targetKey(),c.idempotencyKey(),c.title(),json.writeValueAsString(c.details()),
            c.payloadJson(),c.reason(),c.requestedBy(),Timestamp.from(c.requestedAt()));
    }
    @Override public Optional<PaymentChange> findByKey(UUID school,String key) {
        return jdbc.query("SELECT * FROM payment_change_requests WHERE establishment_id=? AND idempotency_key=?",this::map,school,key).stream().findFirst();
    }
    @Override public Optional<PaymentChange> findForUpdate(UUID school,UUID id) {
        return jdbc.query("SELECT * FROM payment_change_requests WHERE establishment_id=? AND id=? FOR UPDATE",this::map,school,id).stream().findFirst();
    }
    @Override public boolean existsPending(UUID school,String target) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM payment_change_requests WHERE establishment_id=? AND target_key=? AND status='PENDING'",Long.class,school,target)>0;
    }
    @Override public ResultPage<PaymentChange> search(UUID school,String requestedBy,Status status,int page,int size) {
        String where=" FROM payment_change_requests WHERE establishment_id=?";
        List<Object> args=new ArrayList<>(List.of(school));
        if(requestedBy!=null) { where+=" AND requested_by=?";args.add(requestedBy); }
        if(status!=null) { where+=" AND status=?";args.add(status.name()); }
        long total=jdbc.queryForObject("SELECT COUNT(*)"+where,Long.class,args.toArray());
        args.add(size);args.add((long)page*size);
        var content=jdbc.query("SELECT *"+where+" ORDER BY CASE WHEN status='PENDING' THEN 0 ELSE 1 END,requested_at DESC,id LIMIT ? OFFSET ?",this::map,args.toArray());
        return new ResultPage<>(content,page,size,total);
    }
    @Override public long countPending(UUID school,String reviewer) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM payment_change_requests WHERE establishment_id=? AND status='PENDING' AND LOWER(requested_by)<>LOWER(?)",Long.class,school,reviewer);
    }
    @Override public void close(UUID id,Status status,String reviewedBy,Instant reviewedAt,String comment,UUID resultId) {
        jdbc.update("UPDATE payment_change_requests SET status=?,reviewed_by=?,reviewed_at=?,review_comment=?,result_id=? WHERE id=?",
            status.name(),reviewedBy,reviewedAt==null?null:Timestamp.from(reviewedAt),comment,resultId,id);
    }
    @Override public Settings settings(UUID school) {
        return jdbc.query("SELECT approval_required,delegate_employee_id FROM payment_change_settings WHERE establishment_id=?",
            (rs,row)->new Settings(rs.getBoolean("approval_required"),rs.getObject("delegate_employee_id",UUID.class)),school)
            .stream().findFirst().orElse(new Settings(true,null));
    }
    /** L'appelant verrouille l'établissement : deux premières écritures ne peuvent pas se croiser. */
    @Override public void saveSettings(UUID school,Settings settings,String actor,Instant now) {
        if(jdbc.update("UPDATE payment_change_settings SET approval_required=?,delegate_employee_id=?,updated_by=?,updated_at=? WHERE establishment_id=?",
            settings.approvalRequired(),settings.delegateEmployeeId(),actor,Timestamp.from(now),school)==0) {
            jdbc.update("INSERT INTO payment_change_settings(establishment_id,approval_required,delegate_employee_id,updated_by,updated_at) VALUES(?,?,?,?,?)",
                school,settings.approvalRequired(),settings.delegateEmployeeId(),actor,Timestamp.from(now));
        }
    }
    @Override public Set<String> findPermissions(Collection<UUID> employeeIds) {
        if(employeeIds.isEmpty()) { return Set.of(); }
        return named.queryForObject("SELECT COUNT(*) FROM payment_change_settings WHERE delegate_employee_id IN (:ids)",Map.of("ids",employeeIds),Long.class)>0?DELEGATED:Set.of();
    }
}
