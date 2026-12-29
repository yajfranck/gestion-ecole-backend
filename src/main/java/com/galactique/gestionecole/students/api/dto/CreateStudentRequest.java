package com.galactique.gestionecole.students.api.dto;

import java.time.LocalDate;

import jakarta.validation.constraints.NotBlank;
import com.galactique.gestionecole.students.domain.StudentGender;

import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateStudentRequest(
	@NotBlank @Size(max = 100) String firstName,
	@NotBlank @Size(max = 100) String lastName,
	@PastOrPresent LocalDate dateOfBirth, @Size(max=4000) String healthNotes,
	StudentGender gender, @Size(max = 150) String placeOfBirth,
	@Size(max = 40) @Pattern(regexp = "[A-Za-z0-9/\\-\\s]*") String nationalStudentNumber) {
}