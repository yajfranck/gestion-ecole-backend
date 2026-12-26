package com.galactique.gestionecole.remotesessions.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public interface RemoteSessionRepository {
	void insert(RemoteSession session);

	void update(RemoteSession session, String actor);

	Optional<RemoteSession> find(UUID establishmentId, UUID academicYearId, UUID sessionId);

	/** Verrouille la séance jusqu'à la fin de la transaction. */
	Optional<RemoteSession> findForUpdate(UUID establishmentId, UUID academicYearId, UUID sessionId);

	/**
	 * Séances dont le début est dans {@code [from, until[}. Avec {@code from} seul, la plus proche vient d'abord ;
	 * sinon la plus tardive.
	 */
	RemoteSessionPage<RemoteSession> findPage(UUID establishmentId, UUID academicYearId, UUID schoolClassId, Instant from,
		Instant until, int page, int size);

	/** Même filtre et même ordre que {@link #findPage}. */
	RemoteSessionPage<ChildRemoteSession> findPageForStudent(UUID establishmentId, UUID academicYearId, UUID schoolClassId,
		UUID studentId, Instant from, Instant until, int page, int size);

	boolean classExists(UUID establishmentId, UUID schoolClassId);

	boolean subjectAssigned(UUID establishmentId, UUID schoolClassId, UUID subjectId);

	boolean teacherActive(UUID establishmentId, UUID teacherId);

	/** Sérialise les planifications touchant cette classe ou cet enseignant, toujours dans cet ordre. */
	void lockResources(UUID schoolClassId, UUID teacherId);

	boolean overlaps(UUID establishmentId, UUID schoolClassId, UUID teacherId, Instant startsAt, Instant endsAt,
		UUID exceptSessionId);

	/** Élèves inscrits dans la classe, plus ceux dont la participation est déjà saisie. */
	List<StudentParticipation> findParticipation(RemoteSession session);

	int countEnrolled(RemoteSession session, Collection<UUID> studentIds);

	void saveParticipation(RemoteSession session, Map<UUID, ParticipationStatus> entries, String actor, Instant at);
}
