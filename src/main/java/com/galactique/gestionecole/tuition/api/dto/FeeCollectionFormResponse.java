package com.galactique.gestionecole.tuition.api.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.galactique.gestionecole.tuition.application.FeeCollectionService;
import com.galactique.gestionecole.tuition.domain.PaymentOrder;
import com.galactique.gestionecole.tuition.domain.PaymentPlanTerms;

/** Décrit le formulaire d'encaissement à afficher pour un type de frais et, s'il est connu, un élève. */
public record FeeCollectionFormResponse(UUID feeTypeId,String feeTypeCode,String feeTypeName,FeeCollectionService.NextStep nextStep,
    boolean studentCreationAllowed,boolean descriptionRequired,boolean customFeeAllowed,UUID studentId,UUID enrollmentId,
    UUID schoolClassId,List<Option> options) {
    public record PlanChoice(UUID id,String name,boolean defaultPlan) { }
    public record Installment(int order,String label,BigDecimal amount,LocalDate dueOn,LocalDate graceEndsOn) { }
    public record DiscountProposal(String label,BigDecimal amount,LocalDate validUntil,boolean derogationRequired) { }
    public record Option(UUID feeId,UUID chargeId,String name,String description,String currency,List<PlanChoice> allowedPlans,
        UUID selectedPlanId,boolean selectionRequired,BigDecimal gross,BigDecimal discount,BigDecimal net,BigDecimal paid,
        BigDecimal balance,BigDecimal expectedAmount,PaymentPlanTerms.PartialPaymentPolicy partialPaymentPolicy,
        DiscountProposal discountProposal,List<Installment> installments,PaymentOrder.Eligibility paymentEligibility) {
        static Option from(FeeCollectionService.Option o) {
            var discount=o.discountProposal();
            return new Option(o.fee().id(),o.chargeId(),o.fee().name(),o.fee().description(),o.fee().currency(),
                o.allowedPlans().stream().map(p->new PlanChoice(p.id(),p.name(),p.defaultPlan())).toList(),o.selectedPlanId(),o.selectionRequired(),
                o.gross(),o.discount(),o.net(),o.paid(),o.balance(),o.expectedAmount(),o.partialPaymentPolicy(),
                discount==null?null:new DiscountProposal(discount.label(),discount.amount(),discount.validUntil(),discount.derogationRequired()),
                o.installments().stream().map(i->new Installment(i.order(),i.label(),i.amount(),i.dueOn(),i.graceEndsOn())).toList(),o.paymentEligibility());
        }
    }
    public static FeeCollectionFormResponse from(FeeCollectionService.Form f) {
        return new FeeCollectionFormResponse(f.feeType().id(),f.feeType().code(),f.feeType().name(),f.nextStep(),f.studentCreationAllowed(),
            f.descriptionRequired(),f.customFeeAllowed(),f.studentId(),f.enrollmentId(),f.schoolClassId(),f.options().stream().map(Option::from).toList());
    }
}
