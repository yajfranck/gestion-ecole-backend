package com.galactique.gestionecole.enrollments.api.dto;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Élèves déjà inscrits dans la classe à rattacher à la salle ; de 1 à 100 identifiants distincts. */
public record AssignClassroomStudentsRequest(@NotNull @Size(min = 1, max = 100) List<@NotNull UUID> studentIds) {
}
