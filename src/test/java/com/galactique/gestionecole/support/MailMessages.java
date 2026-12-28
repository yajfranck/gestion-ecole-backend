package com.galactique.gestionecole.support;

import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.Properties;

import org.springframework.mail.javamail.JavaMailSender;

import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;

/** Lecture des e-mails confiés à un {@link JavaMailSender} simulé. */
public final class MailMessages {
	private MailMessages() { }

	/** À appeler avant chaque test : le simulateur est remis à zéro entre deux tests. */
	public static void createRealMessages(JavaMailSender mailSender) {
		when(mailSender.createMimeMessage()).thenAnswer(call -> new MimeMessage(Session.getInstance(new Properties())));
	}

	public static String text(MimeMessage message) { return body(message, "text/plain"); }

	public static String html(MimeMessage message) { return body(message, "text/html"); }

	public static String subject(MimeMessage message) {
		try {
			return message.getSubject();
		} catch (MessagingException exception) {
			throw new AssertionError(exception);
		}
	}

	public static String recipient(MimeMessage message) {
		try {
			return message.getRecipients(Message.RecipientType.TO)[0].toString();
		} catch (MessagingException exception) {
			throw new AssertionError(exception);
		}
	}

	private static String body(MimeMessage message, String type) {
		try {
			message.saveChanges();
			String body = find(message, type);
			if (body == null) { throw new AssertionError("Aucune partie " + type); }
			return body.replace("\r\n", "\n");
		} catch (MessagingException | IOException exception) {
			throw new AssertionError(exception);
		}
	}

	private static String find(Part part, String type) throws MessagingException, IOException {
		if (part.isMimeType(type)) { return (String) part.getContent(); }
		if (part.getContent() instanceof Multipart parts) {
			for (int index = 0; index < parts.getCount(); index++) {
				String found = find(parts.getBodyPart(index), type);
				if (found != null) { return found; }
			}
		}
		return null;
	}
}
