package com.galactique.gestionecole.certificates.api.dto;

import java.util.List;

import com.galactique.gestionecole.certificates.application.CertificateAvailability;

/** Aucun montant : un compte peut délivrer un certificat sans accéder aux finances. */
public record CertificateAvailabilityResponse(boolean available, String reason, List<String> unpaidFeeTypes) {
	public static CertificateAvailabilityResponse from(CertificateAvailability availability) {
		return new CertificateAvailabilityResponse(availability.available(),
			availability.reason() == null ? null : availability.reason().name(), availability.unpaidFeeTypes());
	}
}
