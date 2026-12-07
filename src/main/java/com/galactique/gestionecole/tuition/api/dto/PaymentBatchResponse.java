package com.galactique.gestionecole.tuition.api.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record PaymentBatchResponse(UUID id,String receiptNumber,BigDecimal receivedAmount,BigDecimal appliedAmount,
    BigDecimal creditedAmount,String currency,boolean fromCredit,List<TuitionPaymentResponse> payments) { }
