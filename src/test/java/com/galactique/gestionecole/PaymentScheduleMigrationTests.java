package com.galactique.gestionecole;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigDecimal;
import java.sql.DriverManager;
import java.time.LocalDate;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class PaymentScheduleMigrationTests {
    @Test void migratesHistoricChargesAndPartialPaymentsWithoutChangingBalancesOrReceipts() throws Exception {
        String url="jdbc:h2:mem:schedule_migration_"+UUID.randomUUID()+";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE";
        try(var anchor=DriverManager.getConnection(url,"sa","")) {
            Flyway.configure().dataSource(url,"sa","").locations("classpath:db/migration").target("22").load().migrate();
            var jdbc=new JdbcTemplate(new DriverManagerDataSource(url,"sa",""));
            UUID school=UUID.randomUUID(),student=UUID.randomUUID(),year=UUID.randomUUID(),fee=UUID.randomUUID(),charge=UUID.randomUUID();
            jdbc.update("INSERT INTO establishments(id,code,name,created_at,updated_at) VALUES(?,'HIST','Historic',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",school);
            jdbc.update("INSERT INTO students(id,establishment_id,student_number,first_name,last_name,created_at,updated_at) VALUES(?,?,'STU-HIST','Historic','Student',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",student,school);
            jdbc.update("INSERT INTO academic_years(id,establishment_id,name,starts_on,ends_on,created_at,updated_at) VALUES(?,?,'2025-2026',DATE '2025-09-01',DATE '2026-06-30',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",year,school);
            jdbc.update("INSERT INTO tuition_fee_definitions(id,establishment_id,academic_year_id,name,amount,currency,due_date,created_at) VALUES(?,?,?,'Historic tuition',300,'USD',DATE '2026-01-15',CURRENT_TIMESTAMP)",fee,school,year);
            jdbc.update("INSERT INTO student_fee_charges(id,fee_id,establishment_id,academic_year_id,student_id,student_number,student_first_name,student_last_name,name,amount,currency,due_date,created_at) VALUES(?,?,?,?,?,'STU-HIST','Historic','Student','Historic tuition',300,'USD',DATE '2026-01-15',CURRENT_TIMESTAMP)",charge,fee,school,year,student);
            for(int index=1;index<=2;index++) {
                jdbc.update("INSERT INTO tuition_payments(id,charge_id,establishment_id,student_id,receipt_number,amount,currency,payment_method_code,payment_method_name,received_at,recorded_by) VALUES(?,?,?,?,?,50,'USD','CASH','Cash',CURRENT_TIMESTAMP,'historic-user')",UUID.randomUUID(),charge,school,student,"REC-HIST-"+index);
            }
            var migration=Flyway.configure().dataSource(url,"sa","").locations("classpath:db/migration").target("23").load();
            assertEquals(1,migration.migrate().migrationsExecuted);
            assertEquals(new BigDecimal("300.00"),jdbc.queryForObject("SELECT amount FROM student_fee_charges WHERE id=?",BigDecimal.class,charge));
            assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM student_payment_schedules WHERE charge_id=? AND legacy=TRUE",Integer.class,charge));
            assertEquals(LocalDate.of(2026,1,15),jdbc.queryForObject("SELECT due_on FROM student_payment_installments WHERE charge_id=?",LocalDate.class,charge));
            assertEquals(new BigDecimal("200.00"),jdbc.queryForObject("SELECT remaining FROM tuition_installment_balances WHERE charge_id=?",BigDecimal.class,charge));
            assertEquals(new BigDecimal("100.00"),jdbc.queryForObject("SELECT SUM(net_amount) FROM tuition_net_payments WHERE charge_id=?",BigDecimal.class,charge));
            assertEquals(new BigDecimal("250.00"),jdbc.queryForObject("SELECT receipt_balance FROM tuition_payments WHERE receipt_number='REC-HIST-1'",BigDecimal.class));
            assertEquals(new BigDecimal("200.00"),jdbc.queryForObject("SELECT receipt_balance FROM tuition_payments WHERE receipt_number='REC-HIST-2'",BigDecimal.class));
            assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM tuition_payment_allocations WHERE charge_id=?",Integer.class,charge));
            assertEquals(0,migration.migrate().migrationsExecuted);
        }
    }
}
