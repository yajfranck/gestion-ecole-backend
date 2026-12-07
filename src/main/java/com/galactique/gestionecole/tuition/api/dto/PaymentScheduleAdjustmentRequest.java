package com.galactique.gestionecole.tuition.api.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

public record PaymentScheduleAdjustmentRequest(@NotNull Kind kind, UUID installmentId, LocalDate dueOn,
    @Min(0) @Max(365) Integer graceDays, @DecimalMin("0") @Digits(integer=10,fraction=2) BigDecimal discountAmount,
    @Size(max=500) List<@NotNull @Valid Item> installments, @NotBlank @Size(max=1000) String reason) {
    public enum Kind { DEFER, RESCHEDULE, DISCOUNT, WAIVE, CANCEL }
    public record Item(@NotBlank @Size(max=120) String label,
        @NotNull @DecimalMin(value="0",inclusive=false) @Digits(integer=10,fraction=2) BigDecimal amount,
        @NotNull LocalDate dueOn, @Min(0) @Max(365) Integer graceDays) {
        public Item { graceDays = graceDays == null ? 0 : graceDays; }
    }
}
