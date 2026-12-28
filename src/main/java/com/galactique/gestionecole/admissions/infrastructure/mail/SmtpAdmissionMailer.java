package com.galactique.gestionecole.admissions.infrastructure.mail;

import java.util.List;
import java.util.Locale;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import com.galactique.gestionecole.admissions.application.AdmissionMailer;
import com.galactique.gestionecole.admissions.domain.Admission;
import com.galactique.gestionecole.shared.mail.BrandedMailSender;
import com.galactique.gestionecole.shared.mail.MailContent;
import com.galactique.gestionecole.tuition.application.FirstRequiredFeeService.RequiredFee;

@Component
public class SmtpAdmissionMailer implements AdmissionMailer {
	private static final String NOT_REQUESTED = "Si vous n'êtes pas à l'origine de cette demande, ignorez ce message.";

	private final BrandedMailSender sender;
	private final String from;
	private final String clientUrl;

	public SmtpAdmissionMailer(BrandedMailSender sender, @Value("${app.guardians.invitation-from}") String from,
		@Value("${app.admissions.client-url}") String clientUrl) {
		this.sender = sender;
		this.from = from;
		this.clientUrl = clientUrl;
	}

	// Aucune donnée saisie n'est reprise dans ces trois messages : l'adresse n'est pas encore vérifiée.
	@Override
	public void sendRegistration(String email, String token) {
		sender.send(from, email, MailContent.of("Confirmez votre compte parent", "Confirmez votre compte parent")
			.paragraph("Vous avez demandé la création d'un compte parent sur Gestion École.")
			.paragraph("Pour confirmer votre adresse e-mail et terminer votre inscription, choisissez votre mot de passe.")
			.action("Confirmer mon compte",
				UriComponentsBuilder.fromUriString(clientUrl + "/register/confirm").fragment("token=" + token).build().toUriString())
			.note("Ce lien est utilisable une seule fois et valable 24 heures.")
			.note(NOT_REQUESTED));
	}

	@Override
	public void sendAccountExists(String email) {
		sender.send(from, email, MailContent.of("Vous avez déjà un compte Gestion École", "Vous avez déjà un compte")
			.paragraph("Une création de compte a été demandée avec cette adresse e-mail, mais un compte Gestion École y est déjà associé.")
			.paragraph("Connectez-vous avec votre mot de passe habituel. Si vous l'avez oublié, vous pourrez le réinitialiser depuis la page de connexion.")
			.action("Me connecter", clientUrl + "/login")
			.note(NOT_REQUESTED));
	}

	@Override
	public void sendInvitationPending(String email) {
		sender.send(from, email, MailContent.of("Une invitation vous attend déjà", "Une invitation vous attend déjà")
			.paragraph("Une école a déjà enregistré cette adresse e-mail et vous a adressé une invitation.")
			.paragraph("Ouvrez cette invitation pour activer votre compte. Si vous ne la retrouvez pas ou si elle a expiré, demandez à l'école de vous la renvoyer.")
			.note(NOT_REQUESTED));
	}

	@Override
	public void sendChangesRequested(Admission admission, String message) {
		send(admission, about(admission, "Dossier d'admission à compléter", "Votre dossier est à compléter")
			.paragraph("Nous avons examiné le dossier d'admission de " + child(admission) + ". Il nous manque des éléments pour poursuivre son traitement.")
			.quote("Éléments à compléter", message)
			.paragraph("Complétez le dossier, puis renvoyez-le depuis votre espace parent.")
			.action("Compléter le dossier", link(admission)));
	}

	@Override
	public void sendRejection(Admission admission, String reason) {
		send(admission, about(admission, "Réponse à votre demande d'admission", "Réponse à votre demande d'admission")
			.paragraph("Nous vous remercions de l'intérêt porté à notre établissement. Après étude du dossier, nous ne pouvons pas donner une suite favorable à la demande d'admission de "
				+ child(admission) + ".")
			.quote("Motif", reason)
			.action("Consulter la demande", link(admission)));
	}

	@Override
	public void sendAcceptance(Admission admission, List<RequiredFee> fees) {
		var content = about(admission, "Votre demande d'admission est acceptée", "Demande d'admission acceptée")
			.paragraph("Nous avons le plaisir de vous informer que la demande d'admission de " + child(admission) + " est acceptée.")
			.paragraph("Pour poursuivre, réglez le montant ci-dessous auprès de l'école. Vous recevrez l'invitation à rejoindre l'établissement dès l'enregistrement de ce paiement.")
			.details("À régler auprès de l'école");
		fees.stream().filter(fee -> !fee.settled()).forEach(fee -> content.detail(fee.name() + " (" + fee.academicYearName() + ")", amount(fee)));
		send(admission, content.action("Suivre la demande", link(admission)));
	}

	@Override
	public void sendInvitation(Admission admission) {
		send(admission, about(admission, "Invitation à rejoindre " + admission.establishmentName(), "Bienvenue à " + admission.establishmentName())
			.paragraph("La demande d'admission de " + child(admission) + " est acceptée. Nous avons le plaisir de vous inviter à rejoindre notre établissement sur Gestion École.")
			.paragraph("Connectez-vous à votre espace parent, puis acceptez l'invitation.")
			.action("Accepter l'invitation", link(admission)));
	}

	private static String amount(RequiredFee fee) {
		return String.format(Locale.FRANCE, fee.balance().stripTrailingZeros().scale() > 0 ? "%,.2f" : "%,.0f", fee.balance())
			.replace('\u202f', ' ').replace('\u00a0', ' ') + " " + (fee.currency().equals("XAF") ? "FCFA" : fee.currency());
	}

	private static MailContent about(Admission admission, String subject, String title) {
		return MailContent.of(subject, title).school(admission.establishmentName()).recipient(admission.guardianFirstName());
	}

	private static String child(Admission admission) {
		return admission.details().childFirstName() + " " + admission.details().childLastName();
	}

	private String link(Admission admission) {
		return clientUrl + "/parent/admissions/" + admission.id();
	}

	private void send(Admission admission, MailContent content) {
		sender.send(from, admission.guardianEmail(), content);
	}
}
