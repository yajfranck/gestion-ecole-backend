package com.galactique.gestionecole.certificates.application;

import java.util.List;

/** Certificat ou envoi impossible en l’état ; {@code reason} est exposé comme code stable au client. */
public class EnrollmentCertificateConflictException extends RuntimeException {
	public enum Reason {
		ENROLLMENT_NOT_ACTIVE("The student's enrollment for this academic year has been cancelled"),
		REQUIRED_FEES_UNPAID("The student has not settled every fee type required for the certificate"),
		GUARDIAN_EMAIL_MISSING("No selected guardian has an email address");

		private final String detail;

		Reason(String detail) {
			this.detail = detail;
		}
	}

	private final Reason reason;
	private final List<String> unpaidFeeTypes;

	public EnrollmentCertificateConflictException(Reason reason) {
		this(reason, List.of());
	}

	private EnrollmentCertificateConflictException(Reason reason, List<String> unpaidFeeTypes) {
		super(reason.detail);
		this.reason = reason;
		this.unpaidFeeTypes = unpaidFeeTypes;
	}

	public static EnrollmentCertificateConflictException requiredFeesUnpaid(List<String> unpaidFeeTypes) {
		return new EnrollmentCertificateConflictException(Reason.REQUIRED_FEES_UNPAID, List.copyOf(unpaidFeeTypes));
	}

	public List<String> unpaidFeeTypes() {
		return unpaidFeeTypes;
	}

	public Reason reason() {
		return reason;
	}
}
