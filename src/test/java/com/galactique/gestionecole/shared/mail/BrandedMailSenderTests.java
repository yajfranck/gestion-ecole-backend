package com.galactique.gestionecole.shared.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.javamail.JavaMailSender;

import com.galactique.gestionecole.support.MailMessages;

import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

class BrandedMailSenderTests {
	private final JavaMailSender mailSender = mock(JavaMailSender.class);

	private MimeMessage send(String from, MailContent content) {
		MailMessages.createRealMessages(mailSender);
		new BrandedMailSender(mailSender).send(from, "parent@example.org", content);
		var captor = ArgumentCaptor.forClass(MimeMessage.class);
		verify(mailSender).send(captor.capture());
		return captor.getValue();
	}

	@Test
	void sendsTheSameContentAsHtmlAndPlainText() {
		var message = send("ecole@example.org", MailContent.of("Sujet", "Titre").school("Collège Horizon").recipient("Awa")
			.paragraph("Votre dossier est à compléter.").details("À régler").detail("Inscription", "10 000 FCFA")
			.action("Ouvrir", "https://ecole.example.org/a#token=b").note("Valable 48 heures."));
		for (String body : new String[] { MailMessages.text(message), MailMessages.html(message) }) {
			assertThat(body).contains("Bonjour Awa,", "Votre dossier est à compléter.", "Inscription", "10 000 FCFA", "Ouvrir",
				"https://ecole.example.org/a#token=b", "Valable 48 heures.", "Cordialement,", "Collège Horizon");
		}
	}

	@Test
	void escapesTypedValuesInTheHtmlVersion() {
		var message = send("ecole@example.org", MailContent.of("Sujet", "Titre").school("A & B").recipient("<b>Awa</b>")
			.quote("Motif", "Ligne 1\n<a href=\"https://pirate.example\">Ligne 2</a>"));
		assertThat(MailMessages.html(message)).doesNotContain("<b>Awa", "<a href=\"https://pirate").contains("A &amp; B", "Ligne 1<br>&lt;a");
		assertThat(MailMessages.text(message)).contains("Bonjour <b>Awa</b>,");
	}

	@Test
	void namesTheSenderWithoutLettingATypedNameAddAHeader() throws Exception {
		var message = send("ecole@example.org", MailContent.of("Invitation\r\nBcc: x@example.org", "Titre").school("Collège\r\nHorizon"));
		var from = (InternetAddress) message.getFrom()[0];
		assertThat(from.getAddress()).isEqualTo("ecole@example.org");
		assertThat(from.getPersonal()).isEqualTo("Collège Horizon via Gestion École");
		assertThat(message.getSubject()).isEqualTo("Invitation Bcc: x@example.org");
		assertThat(message.getHeader("Bcc")).isNull();
	}

	@Test
	void keepsTheSenderNameSetInTheConfiguration() throws Exception {
		var message = send("Secrétariat <ecole@example.org>", MailContent.of("Sujet", "Titre").school("Collège Horizon"));
		assertThat(((InternetAddress) message.getFrom()[0]).getPersonal()).isEqualTo("Secrétariat");
	}
}
