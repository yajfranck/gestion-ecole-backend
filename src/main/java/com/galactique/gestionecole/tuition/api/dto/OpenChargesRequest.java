package com.galactique.gestionecole.tuition.api.dto;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;

/** @param schoolClassId classe envisagée, null tant qu'elle n'est pas choisie */
public record OpenChargesRequest(@NotNull UUID studentId, UUID schoolClassId) { }
