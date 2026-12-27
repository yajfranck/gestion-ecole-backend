package com.galactique.gestionecole.enrollments.api.dto;

import java.util.UUID;

import com.galactique.gestionecole.enrollments.domain.ClassroomAssignmentCandidate;

/** Élève d'une classe avec sa salle ; salle absente tant qu'il n'y est pas rattaché. */
public record ClassRosterStudentResponse(UUID id, String studentNumber, String firstName, String lastName, UUID classroomId,
	String classroomName) {
	public static ClassRosterStudentResponse from(ClassroomAssignmentCandidate student) {
		return new ClassRosterStudentResponse(student.studentId(), student.studentNumber(), student.firstName(), student.lastName(),
			student.classroomId(), student.classroomName());
	}
}
