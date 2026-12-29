package com.galactique.gestionecole.students.api.dto;

import java.time.LocalDate;

import com.galactique.gestionecole.students.domain.StudentGender;

import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UpdateStudentRequest(
	@Size(min = 1, max = 100) String firstName,
	@Size(min = 1, max = 100) String lastName,
	@PastOrPresent LocalDate dateOfBirth, @Size(max=4000) String healthNotes,
	StudentGender gender, @Size(max = 150) String placeOfBirth,
	@Size(max = 40) @Pattern(regexp = "[A-Za-z0-9/\\-\\s]*") String nationalStudentNumber) {
	public boolean hasChanges() {
		return firstName != null || lastName != null || dateOfBirth != null || healthNotes != null
			|| gender != null || placeOfBirth != null || nationalStudentNumber != null;
	}
}