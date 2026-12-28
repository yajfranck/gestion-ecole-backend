package com.galactique.gestionecole.tuition.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Opération financière sensible demandée par la caisse ; {@code payloadJson} porte la commande à exécuter. */
public record PaymentChange(UUID id,UUID establishmentId,Kind kind,Status status,String targetKey,String idempotencyKey,
    String title,List<Detail> details,String payloadJson,String reason,String requestedBy,Instant requestedAt,
    String reviewedBy,Instant reviewedAt,String reviewComment,UUID resultId) {
    public enum Kind { PAYMENT_PLAN,COLLECTION,ADJUSTMENT,REVERSAL,CREDIT_REFUND }
    public enum Status { PENDING,APPLIED,REJECTED }
    /** Ligne présentée au valideur, qui n'a pas forcément accès aux dossiers concernés. {@code before} est absent sans valeur antérieure. */
    public record Detail(String label,String before,String after) { }
    /** Sans réglage enregistré, la double validation est active. */
    public record Settings(boolean approvalRequired,UUID delegateEmployeeId) { }
}
