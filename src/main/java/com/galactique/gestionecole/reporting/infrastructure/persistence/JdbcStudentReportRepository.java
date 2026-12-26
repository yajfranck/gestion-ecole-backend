package com.galactique.gestionecole.reporting.infrastructure.persistence;

import java.time.*;
import java.util.*;
import java.sql.Timestamp;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.stereotype.Repository;
import com.galactique.gestionecole.reporting.domain.*;

@Repository
public class JdbcStudentReportRepository implements StudentReportRepository {
    private final NamedParameterJdbcTemplate jdbc;
    public JdbcStudentReportRepository(org.springframework.jdbc.core.JdbcTemplate jdbc) { this.jdbc=new NamedParameterJdbcTemplate(jdbc); }
    private record Query(String sql,MapSqlParameterSource params) { }
    private Query query(UUID school,UUID year,StudentReport.Filter f,LocalDate today,ZoneId zone) {
        var params=new MapSqlParameterSource().addValue("school",school).addValue("year",year).addValue("today",today);
        String paymentWhere="";
        if(f.paymentMethodCode()!=null) { paymentWhere+=" AND p.payment_method_code=:method";params.addValue("method",f.paymentMethodCode()); }
        if(f.paymentReason()!=null) { paymentWhere+=" AND LOWER(COALESCE(details.description,'') || ' ' || COALESCE(p.reference,'')) LIKE :reason ESCAPE '!'";params.addValue("reason",like(f.paymentReason())); }
        if(f.from()!=null) { paymentWhere+=" AND p.received_at>=:from";params.addValue("from",Timestamp.from(f.from().atStartOfDay(zone).toInstant())); }
        if(f.to()!=null) { paymentWhere+=" AND p.received_at<:until";params.addValue("until",Timestamp.from(f.to().plusDays(1).atStartOfDay(zone).toInstant())); }
        String sql="""
            WITH paid AS (SELECT charge_id,SUM(net_amount) paid FROM tuition_net_payments WHERE establishment_id=:school GROUP BY charge_id),
            matched AS (SELECT p.charge_id,SUM(p.net_amount) filtered_paid,COUNT(*) payment_count FROM tuition_net_payments p JOIN tuition_payments details ON details.id=p.id AND details.establishment_id=:school
                WHERE p.establishment_id=:school
            """+paymentWhere+"""
                GROUP BY p.charge_id),
            due AS (SELECT charge_id,SUM(CASE WHEN lifecycle='ACTIVE' AND due_on<=:today THEN remaining ELSE 0 END) currently_due,
                MAX(CASE WHEN lifecycle='ACTIVE' AND remaining>0 AND grace_ends_on<:today THEN 1 ELSE 0 END) overdue_flag
                FROM tuition_installment_balances WHERE establishment_id=:school GROUP BY charge_id),
            ledger AS (SELECT s.id student_id,s.student_number,s.first_name,s.last_name,e.school_class_id,cl.name class_name,
                e.classroom_id,room.name classroom_name,e.status enrollment_status,c.id charge_id,c.fee_id,c.name fee_name,t.name fee_type_name,f.fee_type_id,
                c.currency,COALESCE(c.amount,0) amount,COALESCE(p.paid,0) paid,GREATEST(COALESCE(c.amount,0)-COALESCE(p.paid,0),0) remaining,
                COALESCE(d.currently_due,0) currently_due,COALESCE(m.filtered_paid,0) filtered_paid,COALESCE(m.payment_count,0) payment_count,
                COALESCE(d.overdue_flag,0) overdue_flag,
                CASE WHEN c.id IS NULL THEN 'NO_FEES' WHEN c.amount<=COALESCE(p.paid,0) THEN 'PAID'
                    WHEN COALESCE(p.paid,0)>0 THEN 'PARTIALLY_PAID' ELSE 'UNPAID' END payment_status
                FROM students s LEFT JOIN (SELECT n.*,ROW_NUMBER() OVER(PARTITION BY n.student_id
                        ORDER BY CASE WHEN n.status='ACTIVE' THEN 0 ELSE 1 END,n.created_at DESC,n.id) latest
                    FROM enrollments n WHERE n.establishment_id=:school AND n.academic_year_id=:year) e ON e.student_id=s.id AND e.latest=1
                LEFT JOIN school_classes cl ON cl.id=e.school_class_id AND cl.establishment_id=:school
                LEFT JOIN classrooms room ON room.id=e.classroom_id AND room.establishment_id=:school AND room.academic_year_id=:year
                LEFT JOIN student_fee_charges c ON c.student_id=s.id AND c.establishment_id=:school AND c.academic_year_id=:year
                LEFT JOIN tuition_fee_definitions f ON f.id=c.fee_id AND f.establishment_id=:school AND f.academic_year_id=:year
                LEFT JOIN tuition_fee_types t ON t.id=f.fee_type_id AND t.establishment_id=:school
                LEFT JOIN paid p ON p.charge_id=c.id LEFT JOIN matched m ON m.charge_id=c.id LEFT JOIN due d ON d.charge_id=c.id
                WHERE s.establishment_id=:school AND (s.enabled=true OR e.id IS NOT NULL OR c.id IS NOT NULL))
            """;
        String where=" WHERE 1=1";
        var ids=new LinkedHashMap<String,UUID>();ids.put("school_class_id",f.schoolClassId());ids.put("classroom_id",f.classroomId());ids.put("student_id",f.studentId());ids.put("fee_type_id",f.feeTypeId());ids.put("fee_id",f.feeId());
        for(var entry:ids.entrySet()) { if(entry.getValue()!=null) { where+=" AND r."+entry.getKey()+"=:"+entry.getKey();params.addValue(entry.getKey(),entry.getValue()); } }
        if(f.search()!=null) { where+=" AND LOWER(r.first_name || ' ' || r.last_name || ' ' || r.student_number) LIKE :search ESCAPE '!'";params.addValue("search",like(f.search())); }
        if(f.paymentStatus()!=null) { if(f.paymentStatus().equals("OVERDUE")) { where+=" AND r.overdue_flag>0"; } else { where+=" AND r.payment_status=:status";params.addValue("status",f.paymentStatus()); } }
        if(!paymentWhere.isEmpty()) { where+=" AND r.payment_count>0"; }
        return new Query(sql+" SELECT * FROM ledger r"+where,params);
    }
    private static String like(String text) { return "%"+text.toLowerCase(Locale.ROOT).replace("!","!!").replace("%","!%").replace("_","!_")+"%"; }
    private static final String ORDER=" ORDER BY last_name,first_name,student_number,student_id,fee_name,charge_id";
    private final RowMapper<StudentReport.Row> mapper=(rs,index)->new StudentReport.Row(rs.getObject("student_id",UUID.class),rs.getString("student_number"),rs.getString("first_name"),rs.getString("last_name"),
        rs.getObject("school_class_id",UUID.class),rs.getString("class_name"),rs.getObject("classroom_id",UUID.class),rs.getString("classroom_name"),rs.getString("enrollment_status"),
        rs.getObject("charge_id",UUID.class),rs.getObject("fee_id",UUID.class),rs.getString("fee_name"),rs.getString("fee_type_name"),rs.getString("currency"),rs.getBigDecimal("amount"),rs.getBigDecimal("paid"),
        rs.getBigDecimal("remaining"),rs.getBigDecimal("currently_due"),rs.getBigDecimal("filtered_paid"),rs.getString("payment_status"),rs.getInt("overdue_flag")>0);
    @Override public StudentReport.Page find(UUID school,UUID year,StudentReport.Filter f,LocalDate today,ZoneId zone) {
        var q=query(school,year,f,today,zone);
        var count=jdbc.queryForMap("SELECT COUNT(*) total,COUNT(DISTINCT student_id) students FROM ("+q.sql()+") matching",q.params());
        var totals=jdbc.query("SELECT currency,SUM(amount) amount,SUM(paid) paid,SUM(remaining) remaining,SUM(currently_due) currently_due,SUM(filtered_paid) filtered_paid FROM ("+q.sql()+") matching WHERE currency IS NOT NULL GROUP BY currency ORDER BY currency",q.params(),
            (rs,index)->new StudentReport.Total(rs.getString("currency"),rs.getBigDecimal("amount"),rs.getBigDecimal("paid"),rs.getBigDecimal("remaining"),rs.getBigDecimal("currently_due"),rs.getBigDecimal("filtered_paid")));
        var rows=jdbc.query(q.sql()+ORDER+" LIMIT :limit OFFSET :offset",q.params().addValue("limit",f.size()).addValue("offset",(long)f.page()*f.size()),mapper);
        return new StudentReport.Page(rows,f.page(),f.size(),((Number)count.get("total")).longValue(),((Number)count.get("students")).longValue(),totals);
    }
    @Override public List<StudentReport.Row> export(UUID school,UUID year,StudentReport.Filter f,LocalDate today,ZoneId zone) {
        var q=query(school,year,f,today,zone);return jdbc.query(q.sql()+ORDER+" LIMIT 10001",q.params(),mapper);
    }
}
