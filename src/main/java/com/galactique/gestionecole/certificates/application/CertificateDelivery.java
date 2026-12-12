package com.galactique.gestionecole.certificates.application;

import java.util.UUID;

public record CertificateDelivery(UUID guardianId, Status status) {
	public enum Status {
		/** Message accepté par le serveur SMTP ; la réception n’est pas garantie. */
		SENT,
		FAILED,
		NO_EMAIL
	}
}
