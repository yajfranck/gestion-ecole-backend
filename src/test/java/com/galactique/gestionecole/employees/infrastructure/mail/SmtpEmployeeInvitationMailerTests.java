package com.galactique.gestionecole.employees.infrastructure.mail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import com.galactique.gestionecole.employees.domain.Employee;

/**
 * Ces tests existent parce que les tests HTTP remplacent EmployeeInvitationMailer
 * par une lambda : l'implementation SMTP n'etait exercee par aucun test, et une
 * adresse d'expediteur en dur y avait survecu, ignorant
 * app.employees.invitation-from. Un fournisseur comme Gmail refuse d'envoyer au
 * nom d'une adresse etrangere au compte authentifie.
 */
@ExtendWith(MockitoExtension.class)
class SmtpEmployeeInvitationMailerTests {
	private static final String ACCEPT_URL = "https://ecole.example.org:443/accept-invitation";
	private static final String FROM_ADDRESS = "ecole@example.org";

	@Mock
	private JavaMailSender mailSender;

	private Employee employee(String email) {
		return new Employee(
			UUID.randomUUID(), "EMP-001", "Awa", "Diallo", email,
			UUID.randomUUID(), "Directrice", true,
			Set.of("ESTABLISHMENT_ADMIN"), Set.of("ESTABLISHMENT_ADMIN"),
			UUID.randomUUID(), null, Instant.now(), Instant.now());
	}

	private SimpleMailMessage sendAndCapture(String token) {
		new SmtpEmployeeInvitationMailer(mailSender, ACCEPT_URL, FROM_ADDRESS)
			.sendInvitation(employee("awa.diallo@example.org"), token);

		ArgumentCaptor<SimpleMailMessage> captor = ArgumentCaptor.forClass(SimpleMailMessage.class);
		verify(mailSender).send(captor.capture());
		return captor.getValue();
	}

	@Test
	void sendsFromTheConfiguredAddressAndNotAHardcodedOne() {
		SimpleMailMessage message = sendAndCapture("jeton-abc");

		assertNotNull(message.getFrom());
		assertEquals(FROM_ADDRESS, message.getFrom(),
			"L'expediteur doit venir de app.employees.invitation-from : une adresse en dur ferait "
				+ "refuser l'envoi par le fournisseur SMTP du compte authentifie.");
	}

	@Test
	void sendsToTheEmployeeWithTheTokenInTheUrlFragment() {
		SimpleMailMessage message = sendAndCapture("jeton-abc");

		assertNotNull(message.getTo());
		assertEquals(1, message.getTo().length);
		assertEquals("awa.diallo@example.org", message.getTo()[0]);
		assertNotNull(message.getText());
		// Le jeton reste dans le fragment : il n'est donc pas transmis au serveur
		// qui sert la page d'acceptation, ni consigne dans ses journaux d'acces.
		assertTrue(message.getText().contains(ACCEPT_URL + "#token=jeton-abc"),
			"Le corps doit porter l'URL d'acceptation avec le jeton en fragment ; recu : " + message.getText());
	}

	@Test
	void propagatesSendFailureSoTheOnboardingTransactionRollsBack() {
		doThrow(new MailSendException("panne SMTP")).when(mailSender).send(any(SimpleMailMessage.class));

		SmtpEmployeeInvitationMailer mailer =
			new SmtpEmployeeInvitationMailer(mailSender, ACCEPT_URL, FROM_ADDRESS);
		Employee invited = employee("awa.diallo@example.org");

		// Sans propagation, l'onboarding creerait un etablissement et un employe
		// dont l'administrateur ne recevrait jamais son lien d'invitation, et
		// aucun endpoint de renvoi n'existe aujourd'hui pour le rattraper.
		assertThrows(MailSendException.class, () -> mailer.sendInvitation(invited, "jeton-abc"));
	}
}
