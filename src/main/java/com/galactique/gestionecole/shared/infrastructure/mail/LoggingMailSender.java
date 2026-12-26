package com.galactique.gestionecole.shared.infrastructure.mail;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailParseException;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import jakarta.mail.Address;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeUtility;

/** Écrit chaque message dans les logs, sans jamais ouvrir de connexion SMTP. */
class LoggingMailSender extends JavaMailSenderImpl {
	private static final Logger logger = LoggerFactory.getLogger(LoggingMailSender.class);

	/** Point de passage commun aux messages simples et aux messages avec pièce jointe. */
	@Override
	protected void doSend(MimeMessage[] messages, Object[] originalMessages) {
		for (MimeMessage message : messages) {
			try {
				var texts = new ArrayList<String>();
				var attachments = new ArrayList<String>();
				read(message, texts, attachments);
				logger.info("""
					E-mail non envoyé (app.mail.delivery=log)
					De : {}
					À : {}
					Objet : {}
					Pièces jointes : {}

					{}""", addresses(message.getFrom()), addresses(message.getAllRecipients()), message.getSubject(),
					attachments.isEmpty() ? "aucune" : String.join(", ", attachments), String.join("\n", texts));
			} catch (MessagingException | IOException exception) {
				throw new MailParseException(exception);
			}
		}
	}

	/** Le contrôle de santé ne doit pas chercher de serveur SMTP. */
	@Override
	public void testConnection() {
	}

	private static void read(Part part, List<String> texts, List<String> attachments) throws MessagingException, IOException {
		if (part.getFileName() != null) {
			attachments.add(MimeUtility.decodeText(part.getFileName()));
		} else if (part.getContent() instanceof Multipart parts) {
			for (int index = 0; index < parts.getCount(); index++) {
				read(parts.getBodyPart(index), texts, attachments);
			}
		} else if (part.getContent() instanceof String text) {
			texts.add(text);
		}
	}

	private static String addresses(Address[] addresses) {
		return addresses == null ? "" : Arrays.stream(addresses)
			.map(address -> address instanceof InternetAddress internet ? internet.toUnicodeString() : address.toString())
			.collect(Collectors.joining(", "));
	}
}
