package com.galactique.gestionecole.tuition.api.dto;

import jakarta.validation.constraints.NotNull;

public record CertificateRequirementRequest(@NotNull Boolean required) {
}
