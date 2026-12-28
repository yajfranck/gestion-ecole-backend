package com.galactique.gestionecole.admissions.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import com.galactique.gestionecole.tuition.application.StudentPaymentRecorded;

/** Après un versement validé, invite le parent dont la demande attendait ce règlement. */
@Component
public class AdmissionPaymentListener {
	private static final Logger LOGGER = LoggerFactory.getLogger(AdmissionPaymentListener.class);
	private final AdmissionInvitationService invitations;

	public AdmissionPaymentListener(AdmissionInvitationService invitations) {
		this.invitations = invitations;
	}

	@TransactionalEventListener
	public void onPayment(StudentPaymentRecorded payment) {
		try {
			invitations.inviteAfterPayment(payment.studentId());
		} catch (RuntimeException exception) {
			// Le versement est acquis : l'école peut envoyer l'invitation depuis la demande.
			LOGGER.warn("Admission invitation not sent after payment, student={}, cause={}", payment.studentId(),
				exception.getClass().getSimpleName());
		}
	}
}
