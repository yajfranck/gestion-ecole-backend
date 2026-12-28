package com.galactique.gestionecole.admissions.application;

import java.util.List;

import com.galactique.gestionecole.admissions.domain.Admission;
import com.galactique.gestionecole.tuition.application.FirstRequiredFeeService.RequiredFee;

public interface AdmissionMailer {
	void sendRegistration(String email, String token);

	/** L'adresse a déjà un compte : même réponse HTTP, mais l'e-mail oriente vers la connexion. */
	void sendAccountExists(String email);

	/** Une école a déjà invité cette adresse : son invitation reste le seul moyen d'activer l'accès. */
	void sendInvitationPending(String email);

	void sendChangesRequested(Admission admission, String message);

	void sendRejection(Admission admission, String reason);

	/** Demande acceptée : annonce les frais à régler avant l'invitation. */
	void sendAcceptance(Admission admission, List<RequiredFee> fees);

	void sendInvitation(Admission admission);
}
