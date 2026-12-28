package com.galactique.gestionecole.security.infrastructure.mail;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import com.galactique.gestionecole.security.application.PasswordResetMailer;
import com.galactique.gestionecole.shared.mail.BrandedMailSender;
import com.galactique.gestionecole.shared.mail.MailContent;

@Component
public class SmtpPasswordResetMailer implements PasswordResetMailer {
	private final BrandedMailSender sender;
	private final String from;
	private final String clientUrl;

	public SmtpPasswordResetMailer(BrandedMailSender sender, @Value("${app.security.password-reset.from}") String from,
		@Value("${app.security.password-reset.client-url}") String clientUrl) {
		this.sender = sender;
		this.from = from;
		this.clientUrl = clientUrl;
	}

	@Override
	public void sendResetLink(String email, String token) {
		sender.send(from, email, MailContent
			.of("Réinitialisation de votre mot de passe", "Choisissez un nouveau mot de passe")
			.paragraph("Nous avons reçu une demande de réinitialisation du mot de passe de votre compte Gestion École.")
			.action("Choisir un nouveau mot de passe",
				UriComponentsBuilder.fromUriString(clientUrl + "/reset-password").fragment("token=" + token).build().toUriString())
			.note("Ce lien est utilisable une seule fois et valable une heure. Vos appareils connectés devront se reconnecter.")
			.note("Si vous n'êtes pas à l'origine de cette demande, ignorez ce message : votre mot de passe reste inchangé."));
	}
}
