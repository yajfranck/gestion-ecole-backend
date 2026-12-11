package com.galactique.gestionecole.tuition.infrastructure.persistence;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import com.galactique.gestionecole.tuition.domain.*;
import com.galactique.gestionecole.tuition.application.TuitionNotFoundException;

@Repository
public class JdbcPaymentOrderRepository implements PaymentOrderRepository {
    private final JdbcTemplate jdbc;
    public JdbcPaymentOrderRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    @Override public PaymentOrder.Configuration configuration(UUID school) {
        // One statement gives a consistent configuration snapshot even during an administrative change.
        var rows = jdbc.queryForList("SELECT e.payment_order_enabled,e.payment_order_mode,e.payment_order_version,t.id,t.name,t.payment_priority,t.payment_blocking FROM establishments e LEFT JOIN tuition_fee_types t ON t.establishment_id=e.id AND t.enabled=true WHERE e.id=? ORDER BY t.payment_priority,t.id", school);
        if (rows.isEmpty()) { throw new TuitionNotFoundException(); }
        var first = rows.getFirst();
        var types = rows.stream().filter(r -> r.get("id") != null).map(r -> new PaymentOrder.Type((UUID)r.get("id"),
            (String)r.get("name"), ((Number)r.get("payment_priority")).intValue(), (Boolean)r.get("payment_blocking"))).toList();
        return new PaymentOrder.Configuration((Boolean)first.get("payment_order_enabled"), PaymentOrder.Mode.valueOf((String)first.get("payment_order_mode")),
            ((Number)first.get("payment_order_version")).longValue(), types);
    }
    @Override public void save(UUID school, PaymentOrder.Configuration config, String actor) {
        jdbc.update("UPDATE establishments SET payment_order_enabled=?,payment_order_mode=?,payment_order_version=payment_order_version+1,payment_order_updated_by=?,payment_order_updated_at=CURRENT_TIMESTAMP WHERE id=?",
            config.enabled(),config.mode().name(),actor,school);
        for (var type : config.feeTypes()) {
            jdbc.update("UPDATE tuition_fee_types SET payment_priority=?,payment_blocking=?,updated_at=CURRENT_TIMESTAMP WHERE establishment_id=? AND id=? AND enabled=true",
                type.priority(),type.blocking(),school,type.feeTypeId());
        }
    }
}
