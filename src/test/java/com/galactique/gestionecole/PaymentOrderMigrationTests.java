package com.galactique.gestionecole;

import static org.junit.jupiter.api.Assertions.*;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class PaymentOrderMigrationTests {
    @Test void existingSchoolsRemainDisabledAndTypesReceiveDistinctTenantRanks() {
        var source=new DriverManagerDataSource("jdbc:h2:mem:order_migration_"+UUID.randomUUID()+";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","sa","");
        Flyway.configure().dataSource(source).locations("classpath:db/migration").target("23").load().migrate();
        var jdbc=new JdbcTemplate(source);
        for(int school=0;school<2;school++) {
            UUID id=UUID.randomUUID();jdbc.update("INSERT INTO establishments(id,code,name,created_at,updated_at) VALUES(?,?,?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",id,"SCH"+school,"School "+school);
            for(int type=0;type<3;type++) { jdbc.update("INSERT INTO tuition_fee_types(id,establishment_id,code,name,created_at,updated_at) VALUES(?,?,?,?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",UUID.randomUUID(),id,"T"+type,"Type "+type); }
        }
        var migration=Flyway.configure().dataSource(source).locations("classpath:db/migration").target("24").load();
        assertEquals(1,migration.migrate().migrationsExecuted);
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM establishments WHERE payment_order_enabled=false AND payment_order_mode='FULL_PAYMENT' AND payment_order_version=0",Integer.class));
        assertEquals(6,jdbc.queryForObject("SELECT COUNT(*) FROM tuition_fee_types WHERE payment_blocking=true",Integer.class));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM (SELECT establishment_id FROM tuition_fee_types GROUP BY establishment_id HAVING COUNT(DISTINCT payment_priority)=3 AND MIN(payment_priority)=1 AND MAX(payment_priority)=3) ranked",Integer.class));
        assertEquals(0,migration.migrate().migrationsExecuted);
    }
}
