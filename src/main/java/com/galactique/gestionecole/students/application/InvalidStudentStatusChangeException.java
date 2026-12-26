package com.galactique.gestionecole.students.application;

public class InvalidStudentStatusChangeException extends RuntimeException {
	public InvalidStudentStatusChangeException(String message) {
		super(message);
	}
}
