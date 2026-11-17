package com.galactique.gestionecole.students.application;

public class InvalidStudentPageException extends RuntimeException {
	public InvalidStudentPageException() {
		super("page must be non-negative and size must be between 1 and 100");
	}
}
