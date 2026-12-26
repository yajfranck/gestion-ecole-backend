package com.galactique.gestionecole.subscriptions.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SubscriptionReasonRequest(@NotBlank @Size(max = 500) String reason) {
}
