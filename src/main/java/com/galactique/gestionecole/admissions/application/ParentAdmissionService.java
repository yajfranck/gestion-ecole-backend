package com.galactique.gestionecole.admissions.application;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.admissions.application.AdmissionException.Reason;
import com.galactique.gestionecole.admissions.domain.Admission;
import com.galactique.gestionecole.admissions.domain.AdmissionDocument;
import com.galactique.gestionecole.admissions.domain.AdmissionRepository;
import com.galactique.gestionecole.admissions.domain.AdmissionRepository.School;
import com.galactique.gestionecole.admissions.domain.AdmissionSettings;
import com.galactique.gestionecole.admissions.domain.AdmissionStatus;
import com.galactique.gestionecole.establishments.domain.EstablishmentType;
import com.galactique.gestionecole.guardians.domain.Guardian;
import com.galactique.gestionecole.guardians.domain.GuardianRepository;
import com.galactique.gestionecole.schoolclasses.domain.SchoolClass;
import com.galactique.gestionecole.schoolclasses.domain.SchoolClassRepository;
import com.galactique.gestionecole.security.domain.UserAccountRepository;
import com.galactique.gestionecole.shared.ResultPage;

/** Demandes d'admission vues par le parent : il n'accède qu'aux siennes. */
@Service
public class ParentAdmissionService {
	public record SchoolDetail(School school, AdmissionSettings settings, List<SchoolClass> classes, String guardianPhone) { }

	private static final int MAX_IN_PROGRESS = 20;
	private static final int MAX_FILES_PER_TYPE = 5;

	private final AdmissionRepository admissions;
	private final AdmissionFiles files;
	private final UserAccountRepository accounts;
	private final GuardianRepository guardians;
	private final SchoolClassRepository classes;
	private final AdmissionInvitationService invitations;
	private final Clock clock;
	private final long maxStorageBytes;

	public ParentAdmissionService(AdmissionRepository admissions, AdmissionFiles files, UserAccountRepository accounts,
		GuardianRepository guardians, SchoolClassRepository classes, AdmissionInvitationService invitations, Clock clock,
		@Value("${app.admissions.max-storage-per-account-bytes}") long maxStorageBytes) {
		this.maxStorageBytes = maxStorageBytes;
		this.admissions = admissions;
		this.files = files;
		this.accounts = accounts;
		this.guardians = guardians;
		this.classes = classes;
		this.invitations = invitations;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public ResultPage<School> findSchools(EstablishmentType type, String search, int page, int size) {
		requirePage(page, size, search);
		return admissions.findSchools(type, search, clock.instant(), page, size);
	}

	@Transactional(readOnly = true)
	public SchoolDetail findSchool(UUID establishmentId, String username) {
		return new SchoolDetail(admissions.findOpenSchool(establishmentId, clock.instant()).orElseThrow(AdmissionNotFoundException::new),
			admissions.findSettings(establishmentId), classes.findAllByEstablishmentId(establishmentId), guardian(username).phone());
	}

	@Transactional(readOnly = true)
	public ResultPage<Admission> findMine(int page, int size, String username) {
		requirePage(page, size, null);
		return admissions.findByGuardian(guardian(username).id(), page, size);
	}

	@Transactional(readOnly = true)
	public AdmissionDetail find(UUID id, String username) {
		return detail(admissions.findById(id).filter(item -> item.guardianId().equals(guardian(username).id()))
			.orElseThrow(AdmissionNotFoundException::new));
	}

	@Transactional
	public AdmissionDetail create(UUID establishmentId, Admission.Details details, String username) {
		UUID guardian = guardian(username).id();
		requireOpen(establishmentId);
		admissions.lockGuardian(guardian);
		if (admissions.countInProgress(guardian) >= MAX_IN_PROGRESS) {
			throw new AdmissionException(Reason.TOO_MANY_REQUESTS, "Too many admission requests are in progress");
		}
		requireNoDuplicate(guardian, establishmentId, details, null);
		return detail(admissions.findById(admissions.create(establishmentId, guardian, withClass(establishmentId, details), clock.instant())).orElseThrow());
	}

	@Transactional
	public AdmissionDetail update(UUID id, Admission.Details details, String username) {
		Admission admission = editable(id, username);
		requireNoDuplicate(admission.guardianId(), admission.establishmentId(), details, id);
		admissions.updateDetails(id, withClass(admission.establishmentId(), details));
		return detail(admissions.findById(id).orElseThrow());
	}

	@Transactional
	public AdmissionDocument addDocument(UUID id, UUID documentTypeId, byte[] bytes, String fileName, String mediaType, String username) {
		Admission admission = editable(id, username);
		var type = admissions.findSettings(admission.establishmentId()).documentTypes().stream()
			.filter(item -> item.id().equals(documentTypeId)).findFirst()
			.orElseThrow(() -> new AdmissionException(Reason.DOCUMENT_TYPE_UNKNOWN, "This document is not part of the admission file"));
		if (admissions.findDocuments(id).stream().filter(item -> item.documentTypeId().equals(documentTypeId)).count() >= MAX_FILES_PER_TYPE) {
			throw new AdmissionException(Reason.TOO_MANY_DOCUMENTS, "Too many files for this document");
		}
		// Le verrou évite que des envois simultanés dépassent ensemble le plafond.
		admissions.lockGuardian(admission.guardianId());
		if (admissions.sumDocumentSizes(admission.guardianId()) + bytes.length > maxStorageBytes) {
			throw new AdmissionException(Reason.STORAGE_LIMIT, "The storage limit for this account has been reached");
		}
		var stored = files.store(bytes, fileName, mediaType);
		var document = new AdmissionDocument(UUID.randomUUID(), id, type.id(), type.label(), stored.fileName(), stored.mediaType(),
			stored.size(), stored.storageKey(), clock.instant());
		admissions.addDocument(document);
		return document;
	}

	@Transactional
	public void removeDocument(UUID id, UUID documentId, String username) {
		editable(id, username);
		var removed = admissions.findDocuments(id).stream().filter(item -> item.id().equals(documentId)).toList();
		if (removed.isEmpty()) {
			throw new AdmissionNotFoundException();
		}
		files.remove(removed);
	}

	@Transactional(readOnly = true)
	public AdmissionDownload download(UUID id, UUID documentId, String username) {
		return files.open(find(id, username).admission().id(), documentId);
	}

	@Transactional
	public AdmissionDetail submit(UUID id, String username) {
		Admission admission = editable(id, username);
		if (admission.status() == AdmissionStatus.DRAFT) {
			requireOpen(admission.establishmentId());
		}
		// La classe a pu être archivée depuis le choix du parent.
		withClass(admission.establishmentId(), admission.details());
		var provided = admissions.findDocuments(id).stream().map(AdmissionDocument::documentTypeId).toList();
		if (admissions.findSettings(admission.establishmentId()).documentTypes().stream()
			.anyMatch(type -> type.required() && !provided.contains(type.id()))) {
			throw new AdmissionException(Reason.DOCUMENTS_MISSING, "Required documents are missing");
		}
		admissions.updateStatus(id, AdmissionStatus.SUBMITTED, null, clock.instant(), null, null);
		return detail(admissions.findById(id).orElseThrow());
	}

	/** Les pièces d'une demande retirée sont supprimées. */
	@Transactional
	public void withdraw(UUID id, String username) {
		Admission admission = own(id, username);
		if (!admission.status().editable() && admission.status() != AdmissionStatus.SUBMITTED) {
			throw statusChanged();
		}
		files.remove(admissions.findDocuments(id));
		admissions.updateStatus(id, AdmissionStatus.WITHDRAWN, null, admission.submittedAt(), admission.decidedAt(), null);
	}

	/** Seule étape qui donne au parent accès à l'école, par le lien avec l'élève. */
	@Transactional
	public AdmissionDetail acceptInvitation(UUID id, String username) {
		Admission admission = own(id, username);
		if (admission.status() != AdmissionStatus.INVITED) {
			throw statusChanged();
		}
		if (!guardians.existsLink(admission.guardianId(), admission.studentId())) {
			guardians.link(admission.guardianId(), admission.studentId());
		}
		guardians.updateLink(admission.guardianId(), admission.studentId(), admission.details().phone(), null,
			admission.details().relationship());
		admissions.updateStatus(id, AdmissionStatus.JOINED, null, admission.submittedAt(), admission.decidedAt(), null);
		return detail(admissions.findById(id).orElseThrow());
	}

	private AdmissionDetail detail(Admission admission) {
		return new AdmissionDetail(admission, admissions.findSettings(admission.establishmentId()),
			classes.findAllByEstablishmentId(admission.establishmentId()), admissions.findDocuments(admission.id()),
			invitations.expectedFees(admission));
	}

	/** Le libellé vient toujours de la classe de l'école, jamais du client. */
	private Admission.Details withClass(UUID establishmentId, Admission.Details details) {
		SchoolClass schoolClass = java.util.Optional.ofNullable(details.requestedClassId())
			.flatMap(id -> classes.findByIdAndEstablishmentId(id, establishmentId))
			.orElseThrow(() -> new AdmissionException(Reason.CLASS_UNAVAILABLE, "The requested class is not offered by this school"));
		return details.withClass(schoolClass.id(),
			schoolClass.series() == null ? schoolClass.name() : schoolClass.name() + " · " + schoolClass.series());
	}

	private Admission editable(UUID id, String username) {
		Admission admission = own(id, username);
		if (!admission.status().editable()) {
			throw statusChanged();
		}
		return admission;
	}

	private Admission own(UUID id, String username) {
		UUID guardian = guardian(username).id();
		return admissions.findByIdForUpdate(id).filter(item -> item.guardianId().equals(guardian)).orElseThrow(AdmissionNotFoundException::new);
	}

	private Guardian guardian(String username) {
		return accounts.findByUsername(username).filter(account -> account.enabled() && !account.locked())
			.flatMap(account -> guardians.findByUserAccountId(account.id())).filter(Guardian::enabled)
			.orElseThrow(AdmissionAccessDeniedException::new);
	}

	private void requireOpen(UUID establishmentId) {
		if (admissions.findOpenSchool(establishmentId, clock.instant()).isEmpty()) {
			throw new AdmissionException(Reason.SCHOOL_CLOSED, "This school does not accept admission requests");
		}
	}

	private void requireNoDuplicate(UUID guardianId, UUID establishmentId, Admission.Details details, UUID excludedId) {
		if (admissions.existsInProgress(guardianId, establishmentId, details, excludedId)) {
			throw new AdmissionException(Reason.DUPLICATE_REQUEST, "A request is already in progress for this child in this school");
		}
	}

	private static AdmissionException statusChanged() {
		return new AdmissionException(Reason.STATUS_CHANGED, "The current status of the request does not allow this operation");
	}

	private static void requirePage(int page, int size, String search) {
		if (!ResultPage.accepts(page, size, search)) {
			throw new AdmissionException(Reason.INVALID_REQUEST, "Invalid page, size or search");
		}
	}
}
