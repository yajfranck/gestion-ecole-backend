package com.galactique.gestionecole.students.application;

import java.time.LocalDate;

public record UpdateStudentCommand(String firstName, String lastName, LocalDate dateOfBirth, String healthNotes) {
    public UpdateStudentCommand(String firstName,String lastName,LocalDate dateOfBirth) { this(firstName,lastName,dateOfBirth,null); }
	public UpdateStudentCommand(String firstName, String lastName) { this(firstName, lastName, null); }
}
