package com.galactique.gestionecole.employees.application;

public class EmployeeConflictException extends RuntimeException {
	public EmployeeConflictException() {
		this("Employee email or employee number already exists");
	}

	public EmployeeConflictException(String message) {
		super(message);
	}
}
