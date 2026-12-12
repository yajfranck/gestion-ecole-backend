package com.galactique.gestionecole.certificates.application;

/** Certificat ou envoi impossible en l’état ; {@code reason} est exposé comme code stable au client. */
public class EnrollmentCertificateConflictException extends RuntimeException {
	public enum Reason {
		ENROLLMENT_NOT_ACTIVE("The student's enrollment for this academic year has been cancelled"),
		GUARDIAN_EMAIL_MISSING("No selected guardian has an email address");

		private final String detail;

		Reason(String detail) {
			this.detail = detail;
		}
	}

	private final Reason reason;

	public EnrollmentCertificateConflictException(Reason reason) {
		super(reason.detail);
		this.reason = reason;
	}

	public Reason reason() {
		return reason;
	}
}
