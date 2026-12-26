package com.galactique.gestionecole.tuition.api.dto;

import java.util.List;
import java.util.UUID;
import com.galactique.gestionecole.tuition.application.PaymentScheduleApplicationService;
import com.galactique.gestionecole.tuition.domain.PaymentScheduleRepository.*;

public record StudentFinancialSummaryResponse(UUID studentId,UUID academicYearId,List<PaymentScheduleResponse> schedules,
    List<PaymentScheduleApplicationService.CurrencySummary> totals,List<TuitionPaymentResponse> payments,
    List<Reversal> reversals,List<Credit> credits) {
    public static StudentFinancialSummaryResponse from(PaymentScheduleApplicationService.StudentSummary summary) {
        var reversed=summary.reversedByPayment();
        return new StudentFinancialSummaryResponse(summary.studentId(),summary.academicYearId(),summary.schedules().stream().map(PaymentScheduleResponse::from).toList(),
            summary.totals(),summary.payments().stream().map(payment->TuitionPaymentResponse.from(payment,reversed.getOrDefault(payment.id(),java.math.BigDecimal.ZERO))).toList(),summary.reversals(),summary.credits());
    }
}
