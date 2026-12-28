package com.galactique.gestionecole.admissions.application;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.admissions.domain.Admission;
import com.galactique.gestionecole.admissions.domain.AdmissionRepository;
import com.galactique.gestionecole.admissions.domain.AdmissionStatus;
import com.galactique.gestionecole.shared.mail.AfterCommitMail;
import com.galactique.gestionecole.tuition.application.FirstRequiredFeeService;
import com.galactique.gestionecole.tuition.application.FirstRequiredFeeService.RequiredFee;

/** Invitation du parent, envoyée une fois le premier frais requis réglé. */
@Service
public class AdmissionInvitationService {
	private final AdmissionRepository admissions;
	private final AdmissionMailer mailer;
	private final FirstRequiredFeeService fees;
	private final AfterCommitMail mail;

	public AdmissionInvitationService(AdmissionRepository admissions, AdmissionMailer mailer, FirstRequiredFeeService fees,
		AfterCommitMail mail) {
		this.mail = mail;
		this.admissions = admissions;
		this.mailer = mailer;
		this.fees = fees;
	}

	/** Frais annoncés au parent, tant que son invitation attend leur règlement ; vide dans les autres états. */
	@Transactional(readOnly = true)
	public List<RequiredFee> expectedFees(Admission admission) {
		return admission.status() == AdmissionStatus.AWAITING_PAYMENT ? find(admission) : List.of();
	}

	/** Pour l'école : aide à décider avant l'acceptation, puis signale un frais encore à encaisser après l'invitation. */
	@Transactional(readOnly = true)
	public List<RequiredFee> schoolFees(Admission admission) {
		return switch (admission.status()) {
			case SUBMITTED, AWAITING_PAYMENT, INVITED, JOINED -> find(admission);
			default -> List.of();
		};
	}

	/** {@code admission} doit être verrouillée. Retourne faux, sans rien changer, tant que le frais n'est pas réglé. */
	@Transactional
	public boolean inviteIfPaid(Admission admission) {
		if (!FirstRequiredFeeService.satisfied(find(admission))) {
			return false;
		}
		invite(admission, null);
		return true;
	}

	/** Invite sans contrôler le règlement ; le frais reste dû. {@code admission} doit être verrouillée. */
	@Transactional
	public void invite(Admission admission, String decidedBy) {
		admissions.updateStatus(admission.id(), AdmissionStatus.INVITED, null, admission.submittedAt(), admission.decidedAt(), decidedBy);
		mail.send(() -> mailer.sendInvitation(admission), () -> { }, () -> restore(admission, AdmissionStatus.INVITED));
	}

	/** Le versement est déjà validé : un échec d'envoi laisse la demande en attente, à relancer par l'école. */
	public void inviteAfterPayment(UUID studentId) {
		mail.execute(() -> {
			admissions.findAwaitingPayment(studentId).flatMap(item -> admissions.findByIdForUpdate(item.id()))
				.filter(item -> item.status() == AdmissionStatus.AWAITING_PAYMENT).ifPresent(this::inviteIfPaid);
			return null;
		});
	}

	/** E-mail non parti : la demande retrouve son état, sauf si elle a encore changé entre-temps. */
	void restore(Admission previous, AdmissionStatus failed) {
		admissions.findByIdForUpdate(previous.id()).filter(item -> item.status() == failed)
			.ifPresent(item -> admissions.updateStatus(previous.id(), previous.status(), previous.schoolMessage(),
				previous.submittedAt(), previous.decidedAt(), null));
	}

	private List<RequiredFee> find(Admission admission) {
		// Avant l'acceptation, l'enfant n'a pas de fiche : l'identifiant de la demande ne correspond à aucun élève.
		UUID student = admission.studentId() == null ? admission.id() : admission.studentId();
		return fees.find(admission.establishmentId(), student, admission.details().requestedClassId());
	}
}
