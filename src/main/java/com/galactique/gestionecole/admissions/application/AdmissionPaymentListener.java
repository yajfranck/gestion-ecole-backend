package com.galactique.gestionecole.admissions.application;

import java.util.concurrent.RejectedExecutionException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import com.galactique.gestionecole.shared.mail.BackgroundMail;
import com.galactique.gestionecole.tuition.application.StudentPaymentRecorded;

/** Après un versement validé, sans faire attendre l'encaissement, invite le parent dont la demande attendait ce règlement. */
@Component
public class AdmissionPaymentListener {
	private static final Logger LOGGER = LoggerFactory.getLogger(AdmissionPaymentListener.class);
	private final AdmissionInvitationService invitations;
	private final BackgroundMail background;

	public AdmissionPaymentListener(AdmissionInvitationService invitations, BackgroundMail background) {
		this.background = background;
		this.invitations = invitations;
	}

	@TransactionalEventListener
	public void onPayment(StudentPaymentRecorded payment) {
		try {
			background.submit("admission invitation after payment, student=" + payment.studentId(),
				() -> invitations.inviteAfterPayment(payment.studentId()));
		} catch (RejectedExecutionException exception) {
			// Le versement est acquis : l'école peut envoyer l'invitation depuis la demande.
			LOGGER.warn("Admission invitation not queued after payment, student={}", payment.studentId());
		}
	}
}
