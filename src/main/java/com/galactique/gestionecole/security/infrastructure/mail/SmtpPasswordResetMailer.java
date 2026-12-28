package com.galactique.gestionecole.security.infrastructure.mail;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import com.galactique.gestionecole.security.application.PasswordResetMailer;

@Component
public class SmtpPasswordResetMailer implements PasswordResetMailer {
	private final JavaMailSender sender;
	private final String from;
	private final String clientUrl;

	public SmtpPasswordResetMailer(JavaMailSender sender, @Value("${app.security.password-reset.from}") String from,
		@Value("${app.security.password-reset.client-url}") String clientUrl) {
		this.sender = sender;
		this.from = from;
		this.clientUrl = clientUrl;
	}

	@Override
	public void sendResetLink(String email, String token) {
		SimpleMailMessage message = new SimpleMailMessage();
		message.setFrom(from);
		message.setTo(email);
		message.setSubject("Réinitialisez votre mot de passe Gestion École");
		message.setText("Bonjour,\n\nChoisissez un nouveau mot de passe avec ce lien à usage unique, valable une heure :\n"
			+ UriComponentsBuilder.fromUriString(clientUrl + "/reset-password").fragment("token=" + token).build().toUriString()
			+ "\n\nVos appareils connectés devront se reconnecter.\n\nSi vous n'avez rien demandé, ignorez ce message : "
			+ "votre mot de passe reste inchangé.");
		sender.send(message);
	}
}
