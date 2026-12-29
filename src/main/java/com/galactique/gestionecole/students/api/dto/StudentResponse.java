package com.galactique.gestionecole.students.api.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import com.galactique.gestionecole.students.domain.Student;
import com.galactique.gestionecole.students.domain.StudentGender;
import com.galactique.gestionecole.students.domain.StudentStatus;

public record StudentResponse(UUID id, UUID establishmentId, String studentNumber, String firstName,
	String lastName, LocalDate dateOfBirth, boolean enabled, Instant createdAt, Instant updatedAt, String healthNotes,
	StudentStatus status, StudentGender gender, String placeOfBirth, String nationalStudentNumber) {
	/** Les notes de santé ne sortent que pour un lecteur explicitement habilité, et jamais dans une liste. */
	public static StudentResponse from(Student student, boolean includeHealthNotes) {
		return new StudentResponse(student.id(), student.establishmentId(), student.studentNumber(),
			student.firstName(), student.lastName(), student.dateOfBirth(), student.enabled(), student.createdAt(), student.updatedAt(),
			includeHealthNotes ? student.healthNotes() : null, student.status(),
			student.civilStatus().gender(), student.civilStatus().placeOfBirth(),
			student.civilStatus().nationalStudentNumber());
	}
}