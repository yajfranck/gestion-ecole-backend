package com.galactique.gestionecole.admissions.api.dto;

import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

public record CreateAdmissionRequest(@NotNull UUID establishmentId, @NotNull @Valid AdmissionDetailsRequest details) { }
