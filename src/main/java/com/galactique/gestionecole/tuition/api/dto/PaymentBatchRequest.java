package com.galactique.gestionecole.tuition.api.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

public record PaymentBatchRequest(@NotNull @DecimalMin(value="0",inclusive=false) @Digits(integer=10,fraction=2) BigDecimal amount,
    @NotBlank @Pattern(regexp="[A-Za-z]{3}") String currency, @Size(max=40) String paymentMethodCode,
    @Size(max=120) String reference, Boolean acceptOverpayment, Boolean useCredit,
    @Size(max=500) List<@NotNull @Valid AllocationRequest> allocations, @Size(max=500) String description, @Size(max=1000) String derogationReason) {
    public record AllocationRequest(@NotNull UUID installmentId,
        @NotNull @DecimalMin(value="0",inclusive=false) @Digits(integer=10,fraction=2) BigDecimal amount) { }
}
