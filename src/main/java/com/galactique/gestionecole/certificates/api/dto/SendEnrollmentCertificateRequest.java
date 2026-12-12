package com.galactique.gestionecole.certificates.api.dto;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** {@code guardianIds} absent ou vide : tous les tuteurs liés à l’élève. */
public record SendEnrollmentCertificateRequest(@Size(max = 20) List<@NotNull UUID> guardianIds) {
}
