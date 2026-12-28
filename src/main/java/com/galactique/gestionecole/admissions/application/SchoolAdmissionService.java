package com.galactique.gestionecole.admissions.application;

import java.time.Clock;
import java.util.HashSet;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.admissions.application.AdmissionException.Reason;
import com.galactique.gestionecole.admissions.domain.Admission;
import com.galactique.gestionecole.admissions.domain.AdmissionRepository;
import com.galactique.gestionecole.admissions.domain.AdmissionSettings;
import com.galactique.gestionecole.admissions.domain.AdmissionStatus;
import com.galactique.gestionecole.employees.application.EmployeeAccessDeniedException;
import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.employees.application.EmployeeApplicationService;
import com.galactique.gestionecole.establishments.application.EstablishmentApplicationService;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.modules.domain.SchoolModule;
import com.galactique.gestionecole.schoolclasses.domain.SchoolClassRepository;
import com.galactique.gestionecole.shared.ResultPage;
import com.galactique.gestionecole.shared.mail.AfterCommitMail;
import com.galactique.gestionecole.students.application.CreateStudentCommand;
import com.galactique.gestionecole.students.application.StudentApplicationService;

/** Dossier demandé et instruction des demandes, côté école. */
@Service
public class SchoolAdmissionService {
	private final AdmissionRepository admissions;
	private final AdmissionFiles files;
	private final AdmissionMailer mailer;
	private final EmployeeApplicationService employees;
	private final EstablishmentApplicationService establishments;
	private final LicenseApplicationService licenses;
	private final StudentApplicationService students;
	private final SchoolClassRepository classes;
	private final AdmissionInvitationService invitations;
	private final AfterCommitMail mail;
	private final Clock clock;

	public SchoolAdmissionService(AdmissionRepository admissions, AdmissionFiles files, AdmissionMailer mailer,
		EmployeeApplicationService employees, EstablishmentApplicationService establishments, LicenseApplicationService licenses,
		StudentApplicationService students, SchoolClassRepository classes, AdmissionInvitationService invitations, AfterCommitMail mail, Clock clock) {
		this.mail = mail;
		this.admissions = admissions;
		this.files = files;
		this.mailer = mailer;
		this.employees = employees;
		this.establishments = establishments;
		this.licenses = licenses;
		this.students = students;
		this.classes = classes;
		this.invitations = invitations;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public AdmissionSettings findSettings(UUID establishmentId, EmployeeActor actor) {
		requireAccess(establishmentId, actor);
		return admissions.findSettings(establishmentId);
	}

	@Transactional
	public AdmissionSettings updateSettings(UUID establishmentId, AdmissionSettings settings, EmployeeActor actor) {
		requireAccess(establishmentId, actor);
		// Deux enregistrements simultanés du même dossier se suivent au lieu de se mélanger.
		establishments.lockForLicenseManagement(establishmentId);
		if (settings.open() && settings.documentTypes().isEmpty()) {
			throw new AdmissionException(Reason.FILE_REQUIRED, "At least one document is required to open admissions");
		}
		if (settings.open() && classes.findAllByEstablishmentId(establishmentId).isEmpty()) {
			throw new AdmissionException(Reason.CLASS_REQUIRED, "At least one class is required to open admissions");
		}
		Set<UUID> known = admissions.findSettings(establishmentId).documentTypes().stream()
			.map(AdmissionSettings.DocumentType::id).collect(Collectors.toSet());
		Set<UUID> ids = new HashSet<>();
		Set<String> labels = new HashSet<>();
		for (var type : settings.documentTypes()) {
			if (type.id() != null && (!known.contains(type.id()) || !ids.add(type.id()))) {
				throw new AdmissionException(Reason.DOCUMENT_TYPE_UNKNOWN, "Unknown or repeated document");
			}
			if (!labels.add(type.label().toLowerCase(Locale.ROOT))) {
				throw new AdmissionException(Reason.INVALID_REQUEST, "Two documents have the same label");
			}
		}
		admissions.saveSettings(establishmentId, settings, actor.username(), clock.instant());
		return admissions.findSettings(establishmentId);
	}

	@Transactional(readOnly = true)
	public ResultPage<Admission> findAll(UUID establishmentId, AdmissionStatus status, String search, int page, int size, EmployeeActor actor) {
		requireAccess(establishmentId, actor);
		if (!ResultPage.accepts(page, size, search)) {
			throw new AdmissionException(Reason.INVALID_REQUEST, "Invalid page, size or search");
		}
		return admissions.findByEstablishment(establishmentId, status, search, page, size);
	}

	@Transactional(readOnly = true)
	public AdmissionDetail find(UUID establishmentId, UUID id, EmployeeActor actor) {
		requireAccess(establishmentId, actor);
		return detail(admissions.findById(id).filter(item -> visible(item, establishmentId)).orElseThrow(AdmissionNotFoundException::new));
	}

	@Transactional(readOnly = true)
	public AdmissionDownload download(UUID establishmentId, UUID id, UUID documentId, EmployeeActor actor) {
		return files.open(find(establishmentId, id, actor).admission().id(), documentId);
	}

	/** Si l'e-mail échoue, la demande redevient à instruire. */
	public AdmissionDetail requestChanges(UUID establishmentId, UUID id, String message, EmployeeActor actor) {
		return decideAndNotify(establishmentId, id, AdmissionStatus.CHANGES_REQUESTED, message.strip(), actor,
			admission -> mailer.sendChangesRequested(admission, message.strip()));
	}

	/** Si l'e-mail échoue, la demande redevient à instruire. */
	public AdmissionDetail reject(UUID establishmentId, UUID id, String reason, EmployeeActor actor) {
		return decideAndNotify(establishmentId, id, AdmissionStatus.REJECTED, reason.strip(), actor,
			admission -> mailer.sendRejection(admission, reason.strip()));
	}

	private AdmissionDetail decideAndNotify(UUID establishmentId, UUID id, AdmissionStatus status, String message,
		EmployeeActor actor, Consumer<Admission> notification) {
		return mail.execute(() -> {
			Admission admission = require(establishmentId, id, AdmissionStatus.SUBMITTED, actor);
			var result = decide(admission, status, message, actor);
			mail.send(() -> notification.accept(admission), () -> { }, () -> invitations.restore(admission, status));
			return result;
		});
	}

	/**
	 * Crée la fiche élève. Avec {@code paymentRequired}, le parent est invité une fois le premier frais requis réglé, ou tout de suite
	 * si l'école n'en demande aucun. Sinon il est invité tout de suite, et le frais reste dû jusqu'à son encaissement.
	 * L'e-mail part dans la transaction : son échec annule aussi la fiche élève, qui ne peut pas être retirée après coup.
	 */
	@Transactional
	public AdmissionDetail accept(UUID establishmentId, UUID id, boolean paymentRequired, EmployeeActor actor) {
		Admission admission = require(establishmentId, id, AdmissionStatus.SUBMITTED, actor);
		var child = admission.details();
		admissions.attachStudent(id, students.create(establishmentId,
			new CreateStudentCommand(child.childFirstName(), child.childLastName(), child.childDateOfBirth(), null), actor).id());
		decide(admission, AdmissionStatus.AWAITING_PAYMENT, null, actor);
		Admission accepted = admissions.findById(id).orElseThrow();
		if (!paymentRequired) {
			invitations.invite(accepted, actor.username());
		} else if (!invitations.inviteIfPaid(accepted)) {
			mailer.sendAcceptance(accepted, invitations.expectedFees(accepted));
		}
		return detail(admissions.findById(id).orElseThrow());
	}

	/** Renvoie l'invitation, ou l'envoie si le premier frais est réglé, exonéré ou n'est plus demandé.
	 * Sans {@code paymentRequired}, l'envoie même si ce frais reste dû. */
	public void sendInvitation(UUID establishmentId, UUID id, boolean paymentRequired, EmployeeActor actor) {
		mail.execute(() -> {
			invite(establishmentId, id, paymentRequired, actor);
			return null;
		});
	}

	private void invite(UUID establishmentId, UUID id, boolean paymentRequired, EmployeeActor actor) {
		requireAccess(establishmentId, actor);
		Admission admission = lock(establishmentId, id);
		if (admission.status() == AdmissionStatus.INVITED) {
			mail.send(() -> mailer.sendInvitation(admission), () -> { }, () -> { });
		} else if (admission.status() != AdmissionStatus.AWAITING_PAYMENT) {
			throw statusChanged();
		} else if (!paymentRequired) {
			invitations.invite(admission, actor.username());
		} else if (!invitations.inviteIfPaid(admission)) {
			throw new AdmissionException(Reason.FIRST_FEE_UNPAID, "The first required fee has not been paid");
		}
	}

	/** Permet d'inscrire l'élève avant le rattachement du parent, y compris si le module des admissions a été désactivé depuis. */
	@Transactional(readOnly = true)
	public Optional<Admission> findAwaitingPayment(UUID establishmentId, UUID studentId, EmployeeActor actor) {
		requireSchool(establishmentId, actor);
		return admissions.findAwaitingPayment(studentId).filter(item -> item.establishmentId().equals(establishmentId));
	}

	private AdmissionDetail decide(Admission admission, AdmissionStatus status, String message, EmployeeActor actor) {
		admissions.updateStatus(admission.id(), status, message, admission.submittedAt(), clock.instant(), actor.username());
		return detail(admissions.findById(admission.id()).orElseThrow());
	}

	private AdmissionDetail detail(Admission admission) {
		return new AdmissionDetail(admission, admissions.findSettings(admission.establishmentId()),
			classes.findAllByEstablishmentId(admission.establishmentId()), admissions.findDocuments(admission.id()),
			invitations.schoolFees(admission));
	}

	private Admission require(UUID establishmentId, UUID id, AdmissionStatus status, EmployeeActor actor) {
		requireAccess(establishmentId, actor);
		Admission admission = lock(establishmentId, id);
		if (admission.status() != status) {
			throw statusChanged();
		}
		return admission;
	}

	private Admission lock(UUID establishmentId, UUID id) {
		return admissions.findByIdForUpdate(id).filter(item -> visible(item, establishmentId)).orElseThrow(AdmissionNotFoundException::new);
	}

	private static AdmissionException statusChanged() {
		return new AdmissionException(Reason.STATUS_CHANGED, "The current status of the request does not allow this operation");
	}

	private static boolean visible(Admission admission, UUID establishmentId) {
		return admission.establishmentId().equals(establishmentId) && admission.status() != AdmissionStatus.DRAFT
			&& admission.status() != AdmissionStatus.WITHDRAWN;
	}

	private void requireAccess(UUID establishmentId, EmployeeActor actor) {
		if (!licenses.canUseModule(establishmentId, SchoolModule.ADMISSIONS, clock.instant())) {
			throw new AdmissionAccessDeniedException();
		}
		requireSchool(establishmentId, actor);
	}

	private void requireSchool(UUID establishmentId, EmployeeActor actor) {
		try {
			if (employees.findEstablishments(actor).stream().noneMatch(item -> item.enabled() && item.id().equals(establishmentId))) {
				throw new AdmissionNotFoundException();
			}
		} catch (EmployeeAccessDeniedException exception) {
			throw new AdmissionAccessDeniedException();
		}
	}
}
