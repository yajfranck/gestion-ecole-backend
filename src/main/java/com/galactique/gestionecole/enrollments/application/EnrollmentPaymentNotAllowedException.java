package com.galactique.gestionecole.enrollments.application;

public class EnrollmentPaymentNotAllowedException extends RuntimeException {
	public EnrollmentPaymentNotAllowedException() {
		super("Payments are not recorded at enrollment; enroll the student, then use fee-collections");
	}
}
