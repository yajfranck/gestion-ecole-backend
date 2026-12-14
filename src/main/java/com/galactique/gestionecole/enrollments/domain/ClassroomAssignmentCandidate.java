package com.galactique.gestionecole.enrollments.domain;

import java.util.UUID;

/**
 * Élève vu par le rattachement à une salle, avec son inscription active de l'année si elle existe.
 * Les champs d'inscription sont nuls quand l'élève n'a pas d'inscription active.
 */
public record ClassroomAssignmentCandidate(UUID studentId, String studentNumber, String firstName, String lastName,
	UUID enrollmentId, UUID schoolClassId, String className, UUID classroomId, String classroomName) {
}
