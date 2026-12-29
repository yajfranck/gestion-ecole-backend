package com.galactique.gestionecole.shared.mail;

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;

import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;

/**
 * Met en forme et envoie tous les e-mails de l'application : même présentation, version texte jointe à la version HTML.
 * Styles en ligne et tableaux : les messageries ignorent les feuilles de style et une partie du CSS moderne.
 */
@Component
public class BrandedMailSender {
	private static final String BRAND = "Gestion École";
	private static final String CELL = "font-family:Arial,Helvetica,sans-serif;";

	private final JavaMailSender sender;

	public BrandedMailSender(JavaMailSender sender) {
		this.sender = sender;
	}

	public record Attachment(String fileName, byte[] content, String contentType) { }

	public void send(String from, String to, MailContent content) {
		send(from, to, content, null);
	}

	public void send(String from, String to, MailContent content, Attachment attachment) {
		if (to == null) {
			// Parent connecté par téléphone, sans e-mail : l'information reste visible dans l'application.
			return;
		}
		var message = sender.createMimeMessage();
		try {
			var helper = new MimeMessageHelper(message, attachment == null ? MimeMessageHelper.MULTIPART_MODE_RELATED
				: MimeMessageHelper.MULTIPART_MODE_MIXED_RELATED, StandardCharsets.UTF_8.name());
			helper.setFrom(sender(from, content.school));
			helper.setTo(to);
			helper.setSubject(singleLine(content.subject));
			helper.setText(text(content), html(content));
			if (attachment != null) {
				helper.addAttachment(attachment.fileName(), new ByteArrayResource(attachment.content()), attachment.contentType());
			}
			// Évite les réponses automatiques d'absence.
			message.setHeader("Auto-Submitted", "auto-generated");
		} catch (MessagingException | UnsupportedEncodingException exception) {
			throw new MailPreparationException("Unable to prepare the email", exception);
		}
		sender.send(message);
	}

	/** L'adresse vient de la configuration ; seul le nom affiché est ajouté, sauf si la configuration en fixe un. */
	private static InternetAddress sender(String from, String school) throws MessagingException, UnsupportedEncodingException {
		var address = new InternetAddress(from);
		if (address.getPersonal() == null) {
			address.setPersonal(school == null ? BRAND : singleLine(school) + " via " + BRAND, StandardCharsets.UTF_8.name());
		}
		return address;
	}

	private static String greeting(MailContent content) {
		return content.recipient == null ? "Bonjour," : "Bonjour " + content.recipient + ",";
	}

	private static String signature(MailContent content) {
		return content.school == null ? "L'équipe " + BRAND : content.school;
	}

	private static String footer(MailContent content) {
		return content.school == null ? "Message automatique envoyé par " + BRAND + "."
			: "Message automatique envoyé par " + BRAND + " pour " + content.school + ".";
	}

	static String text(MailContent content) {
		var text = new StringBuilder(greeting(content)).append("\n\n");
		content.paragraphs.forEach(paragraph -> text.append(paragraph).append("\n\n"));
		if (content.quote != null) {
			text.append(content.quoteLabel).append(" :\n").append(content.quote).append("\n\n");
		}
		if (!content.details.isEmpty()) {
			text.append(content.detailsLabel).append(" :\n");
			content.details.forEach(detail -> text.append("- ").append(detail.label()).append(" : ").append(detail.value()).append('\n'));
			text.append('\n');
		}
		if (content.actionUrl != null) {
			text.append(content.actionLabel).append(" :\n").append(content.actionUrl).append("\n\n");
		}
		content.notes.forEach(note -> text.append(note).append("\n\n"));
		return text.append("Cordialement,\n").append(signature(content)).append("\n\n--\n").append(footer(content)).append('\n').toString();
	}

	static String html(MailContent content) {
		var html = new StringBuilder("""
			<!DOCTYPE html>
			<html lang="fr"><head><meta charset="UTF-8"><meta name="viewport" content="width=device-width, initial-scale=1">
			<meta name="color-scheme" content="light"><title>""").append(escape(content.subject)).append("""
			</title></head>
			<body style="margin:0;padding:0;background-color:#f4f6fb;">
			<table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" bgcolor="#f4f6fb"><tr><td align="center" style="padding:24px 12px;">
			<table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" bgcolor="#ffffff" style="max-width:600px;border:1px solid #dce1ee;">
			""");
		html.append("<tr><td bgcolor=\"#263a97\" style=\"").append(CELL)
			.append("padding:20px 32px;border-bottom:3px solid #e0455e;color:#ffffff;font-size:18px;line-height:24px;font-weight:bold;\">")
			.append(escape(content.school == null ? BRAND : content.school)).append("</td></tr>\n");
		html.append("<tr><td style=\"").append(CELL).append("padding:32px 32px 24px;color:#363d5c;font-size:16px;line-height:25px;\">\n");
		html.append("<h1 style=\"margin:0 0 20px;color:#151a33;font-size:22px;line-height:29px;\">").append(escape(content.title)).append("</h1>\n");
		paragraph(html, greeting(content));
		content.paragraphs.forEach(text -> paragraph(html, text));
		if (content.quote != null) {
			html.append("<p style=\"margin:0 0 6px;color:#151a33;font-weight:bold;\">").append(escape(content.quoteLabel)).append("</p>\n")
				.append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"margin:0 0 20px;\"><tr><td bgcolor=\"#edf1fd\" style=\"")
				.append(CELL).append("padding:14px 18px;color:#151a33;font-size:15px;line-height:23px;word-break:break-word;\">")
				.append(escape(content.quote).replace("\r\n", "\n").replace("\n", "<br>")).append("</td></tr></table>\n");
		}
		if (!content.details.isEmpty()) {
			html.append("<p style=\"margin:0 0 6px;color:#151a33;font-weight:bold;\">").append(escape(content.detailsLabel)).append("</p>\n")
				.append("<table width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"margin:0 0 20px;border-top:1px solid #dce1ee;\">\n");
			content.details.forEach(detail -> html.append("<tr><td style=\"").append(CELL)
				.append("padding:10px 12px 10px 0;border-bottom:1px solid #dce1ee;color:#363d5c;font-size:15px;line-height:22px;\">").append(escape(detail.label()))
				.append("</td><td align=\"right\" style=\"").append(CELL)
				.append("padding:10px 0;border-bottom:1px solid #dce1ee;color:#151a33;font-size:15px;line-height:22px;font-weight:bold;white-space:nowrap;\">")
				.append(escape(detail.value())).append("</td></tr>\n"));
			html.append("</table>\n");
		}
		if (content.actionUrl != null) {
			String url = escape(content.actionUrl);
			html.append("<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"margin:8px 0 24px;\"><tr><td bgcolor=\"#263a97\" style=\"border-radius:8px;\"><a href=\"")
				.append(url).append("\" style=\"").append(CELL)
				.append("display:inline-block;padding:13px 26px;color:#ffffff;font-size:16px;line-height:20px;font-weight:bold;text-decoration:none;\">")
				.append(escape(content.actionLabel)).append("</a></td></tr></table>\n");
		}
		content.notes.forEach(note -> html.append("<p style=\"margin:0 0 12px;color:#545b78;font-size:14px;line-height:21px;\">").append(escape(note)).append("</p>\n"));
		html.append("<p style=\"margin:24px 0 0;\">Cordialement,<br><strong style=\"color:#151a33;\">").append(escape(signature(content))).append("</strong></p>\n</td></tr>\n");
		html.append("<tr><td style=\"").append(CELL).append("padding:16px 32px 20px;border-top:1px solid #dce1ee;color:#626985;font-size:12px;line-height:18px;\">");
		if (content.actionUrl != null) {
			String url = escape(content.actionUrl);
			html.append("Si le bouton ne fonctionne pas, copiez ce lien dans votre navigateur :<br><a href=\"").append(url)
				.append("\" style=\"color:#3750bd;word-break:break-all;\">").append(url).append("</a><br><br>");
		}
		return html.append(escape(footer(content))).append("</td></tr>\n</table></td></tr></table></body></html>\n").toString();
	}

	private static void paragraph(StringBuilder html, String text) {
		html.append("<p style=\"margin:0 0 16px;\">").append(escape(text)).append("</p>\n");
	}

	private static String escape(String value) {
		return HtmlUtils.htmlEscape(value, StandardCharsets.UTF_8.name());
	}

	/** Un nom saisi avec un retour à la ligne ne doit pas couper un en-tête. */
	private static String singleLine(String value) {
		return value.replaceAll("[\\r\\n]+", " ").strip();
	}
}
