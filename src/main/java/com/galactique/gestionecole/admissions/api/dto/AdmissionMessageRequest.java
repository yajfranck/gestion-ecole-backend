package com.galactique.gestionecole.admissions.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AdmissionMessageRequest(@NotBlank @Size(max = 1000) String message) { }
