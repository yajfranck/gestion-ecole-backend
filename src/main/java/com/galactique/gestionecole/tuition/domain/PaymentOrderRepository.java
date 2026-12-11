package com.galactique.gestionecole.tuition.domain;

import java.util.UUID;

public interface PaymentOrderRepository {
    PaymentOrder.Configuration configuration(UUID establishmentId);
    void save(UUID establishmentId, PaymentOrder.Configuration configuration, String actor);
}
