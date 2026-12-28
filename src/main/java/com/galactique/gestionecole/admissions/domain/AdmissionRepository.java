package com.galactique.gestionecole.admissions.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.galactique.gestionecole.establishments.domain.EstablishmentType;
import com.galactique.gestionecole.shared.ResultPage;

public interface AdmissionRepository {
	record School(UUID id, String name, String city, Set<EstablishmentType> types) { }

	/** Écoles ouvertes qui reçoivent des demandes : réglage ouvert, module actif et licence en cours. */
	ResultPage<School> findSchools(EstablishmentType type, String search, Instant at, int page, int size);

	Optional<School> findOpenSchool(UUID establishmentId, Instant at);

	AdmissionSettings findSettings(UUID establishmentId);

	/** Les pièces absentes de {@code settings} deviennent inactives. */
	void saveSettings(UUID establishmentId, AdmissionSettings settings, String actor, Instant at);

	/** Verrouille le parent : ses demandes sont comptées et créées une par une. */
	void lockGuardian(UUID guardianId);

	/** Octets occupés par les pièces de toutes les demandes du parent. */
	long sumDocumentSizes(UUID guardianId);

	int countInProgress(UUID guardianId);

	boolean existsInProgress(UUID guardianId, UUID establishmentId, Admission.Details details, UUID excludedId);

	UUID create(UUID establishmentId, UUID guardianId, Admission.Details details, Instant at);

	void updateDetails(UUID id, Admission.Details details);

	void updateStatus(UUID id, AdmissionStatus status, String schoolMessage, Instant submittedAt, Instant decidedAt, String decidedBy);

	void attachStudent(UUID id, UUID studentId);

	Optional<Admission> findById(UUID id);

	/** Demande acceptée de cet élève dont le premier frais reste à régler. */
	Optional<Admission> findAwaitingPayment(UUID studentId);

	/** Verrouille la demande jusqu'à la fin de la transaction. */
	Optional<Admission> findByIdForUpdate(UUID id);

	ResultPage<Admission> findByGuardian(UUID guardianId, int page, int size);

	/** Demandes envoyées à l'école, sans les brouillons ni les demandes retirées. */
	ResultPage<Admission> findByEstablishment(UUID establishmentId, AdmissionStatus status, String search, int page, int size);

	List<AdmissionDocument> findDocuments(UUID requestId);

	void addDocument(AdmissionDocument document);

	void deleteDocument(UUID documentId);
}
