package com.galactique.gestionecole.attendance.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.galactique.gestionecole.shared.ResultPage;

public interface AbsenceJustificationRepository {
	/** Sérialise les demandes d'un même élève jusqu'à la fin de la transaction. */
	void lockStudent(UUID studentId);

	/** Vrai si une demande en attente ou acceptée touche déjà la période. */
	boolean overlaps(UUID studentId, UUID academicYearId, LocalDate from, LocalDate to);

	void save(AbsenceJustification justification);

	Optional<AbsenceJustification> find(UUID establishmentId, UUID academicYearId, UUID id);

	/** Même lecture, en verrouillant la demande. */
	Optional<AbsenceJustification> findForUpdate(UUID establishmentId, UUID academicYearId, UUID id);

	/** De la plus récente à la plus ancienne. */
	List<AbsenceJustification> findByStudent(UUID establishmentId, UUID academicYearId, UUID studentId);

	/** {@code status} null retourne toutes les demandes, en attente d'abord. */
	ResultPage<AbsenceJustification> findPage(UUID establishmentId, UUID academicYearId, AbsenceJustificationStatus status, int page, int size);

	void review(UUID id, AbsenceJustificationStatus status, String comment, String username, Instant at);

	void delete(UUID id);

	/** Marque justifiées les absences déjà pointées dans la période ; retourne leur nombre. */
	int justifyRecordedAbsences(AbsenceJustification justification, String username, Instant at);

	/** Inscriptions dont l'absence ce jour-là est couverte par une demande acceptée. */
	Set<UUID> findCoveredEnrollments(Collection<UUID> enrollmentIds, LocalDate date);
}
