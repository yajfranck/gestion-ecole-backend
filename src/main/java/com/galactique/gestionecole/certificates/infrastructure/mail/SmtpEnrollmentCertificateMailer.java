package com.galactique.gestionecole.certificates.infrastructure.mail;

import java.nio.charset.StandardCharsets;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import com.galactique.gestionecole.certificates.application.EnrollmentCertificateMailer;
import com.galactique.gestionecole.certificates.application.EnrollmentCertificatePdf;
import com.galactique.gestionecole.guardians.domain.Guardian;

import jakarta.mail.MessagingException;

@Component
public class SmtpEnrollmentCertificateMailer implements EnrollmentCertificateMailer {
	private final JavaMailSender mailSender;
	private final String fromAddress;

	/** Même expéditeur que les autres messages adressés aux tuteurs. */
	public SmtpEnrollmentCertificateMailer(JavaMailSender mailSender,
		@Value("${app.guardians.invitation-from}") String fromAddress) {
		this.mailSender = mailSender;
		this.fromAddress = fromAddress;
	}

	@Override
	public void send(Guardian guardian, EnrollmentCertificatePdf certificate) {
		var document = certificate.document();
		String student = document.studentFirstName() + " " + document.studentLastName();
		var message = mailSender.createMimeMessage();
		try {
			var helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
			helper.setFrom(fromAddress);
			helper.setTo(guardian.email());
			helper.setSubject("Certificat de scolarité - année " + document.academicYearName());
			helper.setText("Bonjour " + guardian.firstName() + ",\n\n"
				+ "Vous trouverez en pièce jointe le certificat de scolarité de " + student
				+ " pour l'année scolaire " + document.academicYearName() + ".\n\n"
				+ "Cordialement,\n" + document.establishmentName());
			helper.addAttachment(certificate.fileName(), new ByteArrayResource(certificate.content()), "application/pdf");
		} catch (MessagingException exception) {
			throw new MailPreparationException("Unable to prepare the enrollment certificate email", exception);
		}
		mailSender.send(message);
	}
}
