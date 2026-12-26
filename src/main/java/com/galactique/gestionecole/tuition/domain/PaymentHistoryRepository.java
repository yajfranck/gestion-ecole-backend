package com.galactique.gestionecole.tuition.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Recherche des versements d'une année : filtres, tri, totaux et pagination sont calculés par la base. */
public interface PaymentHistoryRepository {
    /** Filtres nuls : aucune restriction. {@code from} est inclus et {@code until} exclu. */
    record Query(UUID establishmentId, UUID academicYearId, String search, UUID schoolClassId, UUID feeTypeId,
        Instant from, Instant until, int page, int size) { }
    /** La classe est celle de l'inscription active de l'année, à défaut de la dernière annulée ; null avant l'inscription. */
    record Entry(UUID id, String receiptNumber, UUID studentId, String studentNumber, String studentFirstName, String studentLastName,
        UUID schoolClassId, String schoolClassName, UUID chargeId, UUID feeId, String feeName, String feeTypeName,
        BigDecimal amount, BigDecimal reversedAmount, String currency, String paymentMethodCode, String paymentMethodName,
        String reference, Instant receivedAt, String recordedBy, String description) { }
    /** Totaux de tout le résultat filtré, dans une devise. */
    record CurrencyTotal(String currency, long payments, BigDecimal received, BigDecimal reversed) { }
    List<Entry> findPage(Query query);
    List<CurrencyTotal> totals(Query query);
}
