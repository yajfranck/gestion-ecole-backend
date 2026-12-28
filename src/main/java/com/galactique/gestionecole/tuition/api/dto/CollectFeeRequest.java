package com.galactique.gestionecole.tuition.api.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import com.galactique.gestionecole.tuition.application.FeeCollectionService;

public record CollectFeeRequest(@NotNull UUID studentId,@NotNull UUID feeTypeId,UUID feeId,@Valid OtherFee otherFee,
    UUID schoolClassId,UUID paymentPlanId,
    @NotNull @DecimalMin(value="0",inclusive=false) @Digits(integer=10,fraction=2) BigDecimal amount,
    @NotBlank @Size(max=40) String paymentMethodCode,@Size(max=120) String reference,@Size(max=500) String description,
    Boolean applyProposedDiscount,@Size(max=1000) String derogationReason,@Size(max=500) List<@NotNull @Min(0) Integer> installmentOrders) {
    public record OtherFee(@Size(max=500) String description,
        @NotNull @DecimalMin(value="0",inclusive=false) @Digits(integer=10,fraction=2) BigDecimal amount,
        @NotBlank @Pattern(regexp="[A-Za-z]{3}") String currency,LocalDate dueDate) { }
    public FeeCollectionService.Command toCommand() {
        return new FeeCollectionService.Command(studentId,feeTypeId,feeId,
            otherFee==null?null:new FeeCollectionService.OtherFee(otherFee.description(),otherFee.amount(),otherFee.currency(),otherFee.dueDate()),
            schoolClassId,paymentPlanId,amount,paymentMethodCode,reference,description,Boolean.TRUE.equals(applyProposedDiscount),
            derogationReason==null || derogationReason.isBlank()?null:derogationReason.strip(),
            installmentOrders==null || installmentOrders.isEmpty()?null:installmentOrders);
    }
}
