package com.galactique.gestionecole.certificates.application;

import java.util.List;

import com.galactique.gestionecole.certificates.application.EnrollmentCertificateConflictException.Reason;

/** {@code reason} est null lorsque le certificat peut être délivré. */
public record CertificateAvailability(Reason reason, List<String> unpaidFeeTypes) {
	public boolean available() {
		return reason == null;
	}
}
