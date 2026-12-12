package com.galactique.gestionecole.certificates.application;

import com.galactique.gestionecole.guardians.domain.Guardian;

public interface EnrollmentCertificateMailer {
	/** Lève une {@link org.springframework.mail.MailException} si le message ne peut pas être remis au serveur SMTP. */
	void send(Guardian guardian, EnrollmentCertificatePdf certificate);
}
