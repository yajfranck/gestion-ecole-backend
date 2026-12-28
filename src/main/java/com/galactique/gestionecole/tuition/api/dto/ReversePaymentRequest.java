package com.galactique.gestionecole.tuition.api.dto;

import java.math.BigDecimal;
import jakarta.validation.constraints.*;

import com.galactique.gestionecole.tuition.application.PaymentScheduleCommands;

public record ReversePaymentRequest(@NotNull @DecimalMin(value="0",inclusive=false) @Digits(integer=10,fraction=2) BigDecimal amount,
    @NotNull Kind kind, @NotBlank @Size(max=1000) String reason) {
    public enum Kind { REFUND, VOID }
    public PaymentScheduleCommands.Reverse toCommand() {
        return new PaymentScheduleCommands.Reverse(amount,PaymentScheduleCommands.ReversalKind.valueOf(kind.name()),reason);
    }
}
