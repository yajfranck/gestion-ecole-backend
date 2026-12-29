package com.galactique.gestionecole.students.application;

import java.time.LocalDate;

import com.galactique.gestionecole.students.domain.StudentGender;

/** Une valeur null conserve l'actuelle ; une chaîne blanche efface les champs facultatifs. */
public record UpdateStudentCommand(String firstName, String lastName, LocalDate dateOfBirth, String healthNotes,
	StudentGender gender, String placeOfBirth, String nationalStudentNumber) {
	public UpdateStudentCommand(String firstName, String lastName, LocalDate dateOfBirth, String healthNotes) {
		this(firstName, lastName, dateOfBirth, healthNotes, null, null, null);
	}
	public UpdateStudentCommand(String firstName, String lastName, LocalDate dateOfBirth) {
		this(firstName, lastName, dateOfBirth, null);
	}
	public UpdateStudentCommand(String firstName, String lastName) { this(firstName, lastName, null); }
}
