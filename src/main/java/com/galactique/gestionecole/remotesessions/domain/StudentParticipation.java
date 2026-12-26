package com.galactique.gestionecole.remotesessions.domain;

import java.util.UUID;

public record StudentParticipation(UUID studentId, String studentNumber, String studentName, ParticipationStatus status) {
}
