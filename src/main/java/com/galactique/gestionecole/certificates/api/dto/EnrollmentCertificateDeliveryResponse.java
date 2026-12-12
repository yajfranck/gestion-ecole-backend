package com.galactique.gestionecole.certificates.api.dto;

import java.util.List;
import java.util.UUID;

import com.galactique.gestionecole.certificates.application.CertificateDelivery;

public record EnrollmentCertificateDeliveryResponse(List<Delivery> deliveries) {
	public record Delivery(UUID guardianId, CertificateDelivery.Status status) {
	}

	public static EnrollmentCertificateDeliveryResponse from(List<CertificateDelivery> deliveries) {
		return new EnrollmentCertificateDeliveryResponse(deliveries.stream()
			.map(delivery -> new Delivery(delivery.guardianId(), delivery.status())).toList());
	}
}
