package com.galactique.gestionecole.assessments.application;

/** {@code supervisor} : peut corriger toutes les matières ; les autres se limitent à celles qu'ils enseignent. */
public record GradeActor(String username, boolean supervisor) {
}
