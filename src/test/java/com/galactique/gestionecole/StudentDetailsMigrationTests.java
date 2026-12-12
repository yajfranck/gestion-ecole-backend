package com.galactique.gestionecole;

import static org.junit.jupiter.api.Assertions.*;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class StudentDetailsMigrationTests {
    @Test void addsOtherWithoutRenamingOrReactivatingAnExistingMethod() {
        var source=new DriverManagerDataSource("jdbc:h2:mem:details_migration_"+UUID.randomUUID()+";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","sa","");
        Flyway.configure().dataSource(source).locations("classpath:db/migration").target("24").load().migrate();var jdbc=new JdbcTemplate(source);
        UUID first=UUID.randomUUID(),second=UUID.randomUUID();
        for(var id:java.util.List.of(first,second))jdbc.update("INSERT INTO establishments(id,code,name,created_at,updated_at) VALUES(?,?,?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",id,id.toString().substring(0,8),"School");
        jdbc.update("INSERT INTO school_payment_methods(id,establishment_id,code,name,enabled) VALUES(?,?,'OTHER','Libellé conservé',false)",UUID.randomUUID(),first);
        var migration=Flyway.configure().dataSource(source).locations("classpath:db/migration").target("25").load();assertEquals(1,migration.migrate().migrationsExecuted);
        assertEquals("Libellé conservé",jdbc.queryForObject("SELECT name FROM school_payment_methods WHERE establishment_id=? AND code='OTHER'",String.class,first));
        assertFalse(jdbc.queryForObject("SELECT enabled FROM school_payment_methods WHERE establishment_id=? AND code='OTHER'",Boolean.class,first));
        assertEquals("AUTRE",jdbc.queryForObject("SELECT name FROM school_payment_methods WHERE establishment_id=? AND code='OTHER'",String.class,second));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM school_payment_methods WHERE code='OTHER'",Integer.class));
        assertEquals(0,migration.migrate().migrationsExecuted);
    }
}
