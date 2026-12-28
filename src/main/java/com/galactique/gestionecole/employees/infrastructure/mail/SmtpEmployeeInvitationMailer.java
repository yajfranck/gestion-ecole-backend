package com.galactique.gestionecole.employees.infrastructure.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.MailSendException;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import com.galactique.gestionecole.employees.application.EmployeeInvitationMailer;
import com.galactique.gestionecole.employees.domain.Employee;
import com.galactique.gestionecole.shared.mail.BrandedMailSender;
import com.galactique.gestionecole.shared.mail.MailContent;

@Component
public class SmtpEmployeeInvitationMailer implements EmployeeInvitationMailer {
	private static final Logger logger = LoggerFactory.getLogger(SmtpEmployeeInvitationMailer.class);

	private final BrandedMailSender mailSender;
	private final String invitationAcceptUrl;
	private final String fromAddress;

	public SmtpEmployeeInvitationMailer(
		BrandedMailSender mailSender,
		@Value("${app.employees.invitation-accept-url}") String invitationAcceptUrl,
		@Value("${app.employees.invitation-from}") String fromAddress) {
		this.mailSender = mailSender;
		this.invitationAcceptUrl = invitationAcceptUrl;
		this.fromAddress = fromAddress;
	}

	@Override
	public void sendInvitation(Employee employee, String invitationToken, String establishmentName) {
		String invitationUrl = UriComponentsBuilder.fromUriString(invitationAcceptUrl)
			.fragment("token=" + invitationToken)
			.build()
			.toUriString();

		var content = MailContent
			.of("Invitation à rejoindre " + establishmentName, "Rejoignez l'équipe de " + establishmentName)
			.school(establishmentName)
			.recipient(employee.firstName())
			.paragraph(establishmentName + " vous a créé un accès à Gestion École, son outil de gestion, en tant que : " + employee.positionName() + ".")
			.paragraph("Pour l'activer, choisissez votre mot de passe. Vous vous connecterez ensuite avec cette adresse e-mail.")
			.action("Activer mon accès", invitationUrl)
			.note("Ce lien est personnel, utilisable une seule fois et valable 48 heures.")
			.note("Si vous ne connaissez pas cet établissement, ignorez ce message.");

		logger.info("Envoi de l’invitation par email pour employeeId={}", employee.id());
		try {
			// L'expéditeur vient de app.employees.invitation-from, qui retombe sur SMTP_USERNAME : un fournisseur
			// refuse une adresse étrangère au compte authentifié.
			mailSender.send(fromAddress, employee.email(), content);
			logger.info("Invitation par email envoyée pour employeeId={}", employee.id());
		} catch (MailException exception) {
			logger.error("Échec de l’envoi de l’invitation par email pour employeeId={}", employee.id(), exception);
			throw new MailSendException("Échec de l’envoi de l’invitation pour employeeId=" + employee.id(), exception);
		}
	}
}
