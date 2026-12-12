package com.galactique.gestionecole.tuition.api.dto;

import java.math.BigDecimal;
import java.util.UUID;

import com.galactique.gestionecole.tuition.application.FeeCollectionService;

public record FeeCollectionResponse(UUID feeId,UUID chargeId,BigDecimal discount,BigDecimal net,BigDecimal totalPaid,
    BigDecimal balance,TuitionPaymentResponse payment) {
    public static FeeCollectionResponse from(FeeCollectionService.Result r) {
        return new FeeCollectionResponse(r.feeId(),r.chargeId(),r.discount(),r.net(),r.totalPaid(),r.balance(),TuitionPaymentResponse.from(r.payment()));
    }
}
