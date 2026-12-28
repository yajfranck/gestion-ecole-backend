package com.galactique.gestionecole.certificates.infrastructure.mail;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.galactique.gestionecole.certificates.application.EnrollmentCertificateMailer;
import com.galactique.gestionecole.certificates.application.EnrollmentCertificatePdf;
import com.galactique.gestionecole.guardians.domain.Guardian;
import com.galactique.gestionecole.shared.mail.BrandedMailSender;
import com.galactique.gestionecole.shared.mail.MailContent;

@Component
public class SmtpEnrollmentCertificateMailer implements EnrollmentCertificateMailer {
	private final BrandedMailSender mailSender;
	private final String fromAddress;

	/** Même expéditeur que les autres messages adressés aux tuteurs. */
	public SmtpEnrollmentCertificateMailer(BrandedMailSender mailSender,
		@Value("${app.guardians.invitation-from}") String fromAddress) {
		this.mailSender = mailSender;
		this.fromAddress = fromAddress;
	}

	@Override
	public void send(Guardian guardian, EnrollmentCertificatePdf certificate) {
		var document = certificate.document();
		String student = document.studentFirstName() + " " + document.studentLastName();
		mailSender.send(fromAddress, guardian.email(), MailContent
			.of("Certificat de scolarité - année " + document.academicYearName(), "Certificat de scolarité")
			.school(document.establishmentName())
			.recipient(guardian.firstName())
			.paragraph("Vous trouverez en pièce jointe le certificat de scolarité de " + student
				+ " pour l'année scolaire " + document.academicYearName() + ".")
			.paragraph("Pour toute question, contactez directement l'établissement."),
			new BrandedMailSender.Attachment(certificate.fileName(), certificate.content(), "application/pdf"));
	}
}
