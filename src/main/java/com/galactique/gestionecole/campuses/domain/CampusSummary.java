package com.galactique.gestionecole.campuses.domain;

import java.util.UUID;

/** {@code campusId} nul : salles et inscriptions sans campus. {@code capacity} nul : aucune salle active. */
public record CampusSummary(UUID campusId, String campusName, long classroomCount, Long capacity, long enrolledCount) {
}
