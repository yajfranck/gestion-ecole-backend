package com.galactique.gestionecole.admissions.infrastructure.mail;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import com.galactique.gestionecole.admissions.application.AdmissionMailer;
import com.galactique.gestionecole.admissions.domain.Admission;
import com.galactique.gestionecole.tuition.application.FirstRequiredFeeService.RequiredFee;

@Component
public class SmtpAdmissionMailer implements AdmissionMailer {
	private final JavaMailSender sender;
	private final String from;
	private final String clientUrl;

	public SmtpAdmissionMailer(JavaMailSender sender, @Value("${app.guardians.invitation-from}") String from,
		@Value("${app.admissions.client-url}") String clientUrl) {
		this.sender = sender;
		this.from = from;
		this.clientUrl = clientUrl;
	}

	// Aucune donnée saisie n'est reprise dans ces trois messages : l'adresse n'est pas encore vérifiée.
	@Override
	public void sendRegistration(String email, String token) {
		send(email, "Confirmez votre compte parent Gestion École", "Bonjour,\n\n"
			+ "Choisissez votre mot de passe avec ce lien à usage unique, valable 24 heures :\n"
			+ UriComponentsBuilder.fromUriString(clientUrl + "/register/confirm").fragment("token=" + token).build().toUriString()
			+ "\n\nSi vous n'avez pas demandé de compte, ignorez ce message.");
	}

	@Override
	public void sendAccountExists(String email) {
		send(email, "Vous avez déjà un compte Gestion École", "Bonjour,\n\n"
			+ "Un compte existe déjà avec cette adresse. Connectez-vous ici :\n" + clientUrl + "/login"
			+ "\n\nSi vous n'avez rien demandé, ignorez ce message.");
	}

	@Override
	public void sendInvitationPending(String email) {
		send(email, "Une invitation vous attend déjà", "Bonjour,\n\n"
			+ "Une école a déjà enregistré cette adresse. Ouvrez l'invitation reçue par e-mail pour activer votre compte, "
			+ "ou demandez à l'école de la renvoyer.\n\nSi vous n'avez rien demandé, ignorez ce message.");
	}

	@Override
	public void sendChangesRequested(Admission admission, String message) {
		send(admission.guardianEmail(), "Votre dossier d'admission est à compléter", greeting(admission)
			+ admission.establishmentName() + " vous demande de compléter le dossier de " + child(admission) + " :\n\n" + message
			+ "\n\nComplétez-le puis renvoyez-le :\n" + link(admission));
	}

	@Override
	public void sendRejection(Admission admission, String reason) {
		send(admission.guardianEmail(), "Réponse à votre demande d'admission", greeting(admission)
			+ admission.establishmentName() + " n'a pas retenu la demande de " + child(admission) + ".\n\nMotif : " + reason
			+ "\n\nDétail de la demande :\n" + link(admission));
	}

	@Override
	public void sendAcceptance(Admission admission, List<RequiredFee> fees) {
		String expected = fees.stream().filter(fee -> !fee.settled()).map(fee -> "- " + fee.name() + " (" + fee.academicYearName() + ") : "
			+ amount(fee)).collect(Collectors.joining("\n"));
		send(admission.guardianEmail(), "Votre demande d'admission est acceptée", greeting(admission)
			+ admission.establishmentName() + " a accepté la demande de " + child(admission) + ".\n\n"
			+ "Pour poursuivre, réglez auprès de l'école :\n" + expected
			+ "\n\nVous recevrez l'invitation à rejoindre l'école dès que ce paiement sera enregistré.\n\nSuivi de la demande :\n"
			+ link(admission));
	}

	private static String amount(RequiredFee fee) {
		return String.format(Locale.FRANCE, fee.balance().stripTrailingZeros().scale() > 0 ? "%,.2f" : "%,.0f", fee.balance())
			.replace('\u202f', ' ').replace('\u00a0', ' ') + " " + (fee.currency().equals("XAF") ? "FCFA" : fee.currency());
	}

	@Override
	public void sendInvitation(Admission admission) {
		send(admission.guardianEmail(), "Invitation à rejoindre l'école", greeting(admission)
			+ admission.establishmentName() + " a accepté la demande de " + child(admission) + " et vous invite à rejoindre l'école.\n\n"
			+ "Connectez-vous et acceptez l'invitation pour accéder à l'établissement :\n" + link(admission));
	}

	private static String greeting(Admission admission) {
		return "Bonjour " + admission.guardianFirstName() + ",\n\n";
	}

	private static String child(Admission admission) {
		return admission.details().childFirstName() + " " + admission.details().childLastName();
	}

	private String link(Admission admission) {
		return clientUrl + "/parent/admissions/" + admission.id();
	}

	private void send(String to, String subject, String text) {
		SimpleMailMessage message = new SimpleMailMessage();
		message.setFrom(from);
		message.setTo(to);
		message.setSubject(subject);
		message.setText(text);
		sender.send(message);
	}
}
