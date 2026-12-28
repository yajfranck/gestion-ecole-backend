package com.galactique.gestionecole.tuition.domain;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import com.galactique.gestionecole.shared.ResultPage;

public interface PaymentChangeRepository {
    void add(PaymentChange change);
    Optional<PaymentChange> findByKey(UUID school,String idempotencyKey);
    Optional<PaymentChange> findForUpdate(UUID school,UUID id);
    boolean existsPending(UUID school,String targetKey);
    /** Demandes en attente d'abord, puis les plus récentes ; {@code requestedBy} nul pour toutes. */
    ResultPage<PaymentChange> search(UUID school,String requestedBy,PaymentChange.Status status,int page,int size);
    void close(UUID id,PaymentChange.Status status,String reviewedBy,Instant reviewedAt,String comment,UUID resultId);
    PaymentChange.Settings settings(UUID school);
    void saveSettings(UUID school,PaymentChange.Settings settings,String actor,Instant now);
}
