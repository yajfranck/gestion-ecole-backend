package com.galactique.gestionecole.assessments.application;

public class GradeNotFoundException extends RuntimeException {
	public GradeNotFoundException() { super("Grading context not found"); }
}
