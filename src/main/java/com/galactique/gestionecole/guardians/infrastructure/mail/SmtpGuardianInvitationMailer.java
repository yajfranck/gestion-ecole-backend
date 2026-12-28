package com.galactique.gestionecole.guardians.infrastructure.mail;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import com.galactique.gestionecole.guardians.application.GuardianInvitationMailer;
import com.galactique.gestionecole.guardians.domain.Guardian;
import com.galactique.gestionecole.shared.mail.BrandedMailSender;
import com.galactique.gestionecole.shared.mail.MailContent;

@Component
public class SmtpGuardianInvitationMailer implements GuardianInvitationMailer {
	private final BrandedMailSender mailSender;
	private final String invitationAcceptUrl;
	private final String fromAddress;

	public SmtpGuardianInvitationMailer(BrandedMailSender mailSender,
		@Value("${app.guardians.invitation-accept-url}") String invitationAcceptUrl,
		@Value("${app.guardians.invitation-from}") String fromAddress) {
		this.mailSender = mailSender;
		this.invitationAcceptUrl = invitationAcceptUrl;
		this.fromAddress = fromAddress;
	}

	@Override
	public void sendInvitation(Guardian guardian, String invitationToken, String establishmentName) {
		String invitationUrl = UriComponentsBuilder.fromUriString(invitationAcceptUrl)
			.fragment("token=" + invitationToken).build().toUriString();
		mailSender.send(fromAddress, guardian.email(), MailContent
			.of("Votre accès à l'espace famille de " + establishmentName, "Activez votre espace famille")
			.school(establishmentName)
			.recipient(guardian.firstName())
			.paragraph(establishmentName + " vous invite à rejoindre son espace famille en ligne, pour suivre la scolarité de votre enfant.")
			.paragraph("Pour activer votre accès, choisissez votre mot de passe. Vous vous connecterez ensuite avec cette adresse e-mail.")
			.action("Activer mon accès", invitationUrl)
			.note("Ce lien est personnel, utilisable une seule fois et valable 48 heures.")
			.note("Si vous ne connaissez pas cet établissement, ignorez ce message."));
	}
}
