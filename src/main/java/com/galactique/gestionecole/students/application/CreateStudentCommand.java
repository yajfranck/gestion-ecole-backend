package com.galactique.gestionecole.students.application;

import java.time.LocalDate;

import com.galactique.gestionecole.students.domain.StudentCivilStatus;

public record CreateStudentCommand(String firstName, String lastName, LocalDate dateOfBirth, String healthNotes,
	StudentCivilStatus civilStatus) {
	public CreateStudentCommand(String firstName, String lastName, LocalDate dateOfBirth, String healthNotes) {
		this(firstName, lastName, dateOfBirth, healthNotes, StudentCivilStatus.UNKNOWN);
	}
	public CreateStudentCommand(String firstName, String lastName, LocalDate dateOfBirth) {
		this(firstName, lastName, dateOfBirth, null);
	}
	public CreateStudentCommand(String firstName, String lastName) { this(firstName, lastName, null); }
}
