package com.galactique.gestionecole.tuition.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Recherche des créances non soldées : filtre, solde, retard, tri et pagination sont calculés par la base. */
public interface OutstandingChargeRepository {
    /** Une créance est en retard si au moins une échéance a dépassé son délai de grâce. */
    enum DueStatus { OVERDUE, NOT_OVERDUE }
    /** Filtres nuls : aucune restriction. {@code byPaymentOrder} place d'abord les types de frais selon l'ordre de paiement de l'établissement. */
    record Query(UUID establishmentId, UUID academicYearId, String search, UUID schoolClassId, UUID feeTypeId, DueStatus dueStatus,
        boolean byPaymentOrder, LocalDate today, int page, int size) { }
    /** Totaux de tout le résultat filtré ; le montant en retard est le reste dû des seules échéances dépassées. */
    record CurrencyTotal(String currency, long charges, BigDecimal balance, BigDecimal overdueBalance) { }
    List<StudentFeeCharge> findPage(Query query);
    List<CurrencyTotal> totals(Query query);
}
