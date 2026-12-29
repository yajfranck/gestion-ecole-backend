package com.galactique.gestionecole.attendance.api.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Le commentaire est obligatoire pour un refus. */
public record ReviewAbsenceJustificationRequest(@NotNull Boolean accepted, @Size(max = 500) String comment) { }
