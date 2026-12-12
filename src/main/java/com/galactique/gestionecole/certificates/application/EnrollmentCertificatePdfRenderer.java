package com.galactique.gestionecole.certificates.application;

public interface EnrollmentCertificatePdfRenderer {
	byte[] render(EnrollmentCertificateDocument document);
}
