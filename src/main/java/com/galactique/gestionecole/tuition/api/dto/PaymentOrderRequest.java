package com.galactique.gestionecole.tuition.api.dto;

import java.util.List;
import java.util.UUID;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import com.galactique.gestionecole.tuition.domain.PaymentOrder;

public record PaymentOrderRequest(@NotNull Boolean enabled, @NotNull PaymentOrder.Mode mode,
    @NotNull @PositiveOrZero Long version, @NotNull @Size(max=1000) List<@NotNull @Valid Entry> feeTypes) {
    public record Entry(@NotNull UUID feeTypeId, @NotNull Boolean blocking) { }
}
