package com.galactique.gestionecole.technicaladmins.infrastructure.mail;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import com.galactique.gestionecole.shared.mail.BrandedMailSender;
import com.galactique.gestionecole.shared.mail.MailContent;
import com.galactique.gestionecole.technicaladmins.application.TechnicalAdminMailer;

@Component
public class SmtpTechnicalAdminMailer implements TechnicalAdminMailer {
	private final BrandedMailSender sender;
	private final String from;
	private final String acceptUrl;

	public SmtpTechnicalAdminMailer(BrandedMailSender sender, @Value("${app.technical-admins.invitation-from}") String from,
		@Value("${app.technical-admins.invitation-accept-url}") String acceptUrl) {
		this.sender = sender;
		this.from = from;
		this.acceptUrl = acceptUrl;
	}

	@Override
	public void sendInvitation(String email, String firstName, String token) {
		sender.send(from, email, MailContent
			.of("Invitation à administrer Gestion École", "Devenez administrateur technique")
			.recipient(firstName)
			.paragraph("Un accès d'administrateur technique à la plateforme Gestion École vous a été ouvert.")
			.paragraph("Pour l'activer, choisissez votre mot de passe. Vous vous connecterez ensuite avec cette adresse e-mail.")
			.action("Activer mon accès", UriComponentsBuilder.fromUriString(acceptUrl).fragment("token=" + token).build().toUriString())
			.note("Ce lien est personnel, utilisable une seule fois et valable 48 heures. Ne le transférez pas.")
			.note("Si vous n'attendiez pas cette invitation, ignorez ce message."));
	}
}
