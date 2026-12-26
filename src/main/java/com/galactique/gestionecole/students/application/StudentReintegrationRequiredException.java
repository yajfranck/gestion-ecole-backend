package com.galactique.gestionecole.students.application;

/** Un élève transféré ou sorti doit être réintégré avant une nouvelle inscription. */
public class StudentReintegrationRequiredException extends RuntimeException {
	public StudentReintegrationRequiredException() {
		super("The student was transferred or has left; reintegrate the record before enrolling");
	}
}
