package com.galactique.gestionecole.tuition.api.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import com.galactique.gestionecole.tuition.domain.PaymentScheduleRepository.*;

public record PaymentScheduleResponse(Schedule schedule, String name, String currency, BigDecimal netAmount, BigDecimal paid,
    BigDecimal remaining, BigDecimal currentlyDue, BigDecimal futureAmount, List<InstallmentResponse> installments, com.galactique.gestionecole.tuition.domain.PaymentOrder.Eligibility paymentEligibility) {
    public static PaymentScheduleResponse from(com.galactique.gestionecole.tuition.application.PaymentScheduleApplicationService.ScheduleView view) {
        return new PaymentScheduleResponse(view.schedule(),view.name(),view.currency(),view.netAmount(),view.paid(),view.remaining(),view.currentlyDue(),view.futureAmount(),
            view.installments().stream().map(i->InstallmentResponse.from(i,view.asOf())).toList(),view.paymentEligibility());
    }
    public record InstallmentResponse(Installment installment, BigDecimal remaining, String status, boolean overdue) {
        public static InstallmentResponse from(Installment installment,LocalDate asOf) {
            return new InstallmentResponse(installment,installment.balance(),installment.status(),installment.overdue(asOf));
        }
    }
}
