package com.galactique.gestionecole.certificates.application;

public record EnrollmentCertificatePdf(String fileName, byte[] content, EnrollmentCertificateDocument document) {
}
