package com.galactique.gestionecole.tuition.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import com.galactique.gestionecole.tuition.domain.PaymentPlanTerms;
import com.galactique.gestionecole.enrollments.application.EnrollmentFinancialSelection;

public final class PaymentScheduleCommands {
    private PaymentScheduleCommands() { }
    public record Plan(UUID feeTypeId,UUID feeId,UUID academicYearId,List<UUID> schoolClassIds,List<UUID> studentIds,String enrollmentType,
        String name,boolean defaultPlan,UUID replacesPlanId,PaymentPlanTerms terms) { }
    public record Preview(UUID studentId,UUID schoolClassId,List<EnrollmentFinancialSelection> financialSelections) { }
    public record Allocation(UUID installmentId,BigDecimal amount) { }
    public record Batch(BigDecimal amount,String currency,String paymentMethodCode,String reference,
        boolean acceptOverpayment,boolean useCredit,List<Allocation> allocations, @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL) String description,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL) String derogationReason) {
        public Batch(BigDecimal amount,String currency,String paymentMethodCode,String reference,boolean acceptOverpayment,boolean useCredit,List<Allocation> allocations) {
            this(amount,currency,paymentMethodCode,reference,acceptOverpayment,useCredit,allocations,null,null);
        }
    }
    public record Adjustment(AdjustmentKind kind,UUID installmentId,LocalDate dueOn,Integer graceDays,
        BigDecimal discountAmount,List<Item> installments,String reason) { }
    public enum AdjustmentKind { DEFER,RESCHEDULE,DISCOUNT,WAIVE,CANCEL }
    public record Item(String label,BigDecimal amount,LocalDate dueOn,int graceDays) { }
    public record Reverse(BigDecimal amount,ReversalKind kind,String reason) { }
    public enum ReversalKind { REFUND,VOID }
}
