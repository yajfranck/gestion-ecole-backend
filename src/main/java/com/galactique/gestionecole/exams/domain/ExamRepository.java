package com.galactique.gestionecole.exams.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface ExamRepository {
	List<ExamSession> findSessions(UUID establishmentId, UUID academicYearId);

	Optional<ExamSession> findSession(UUID establishmentId, UUID academicYearId, UUID sessionId);

	/** Sérialise les changements de candidats et de pièces d'une session. */
	void lockSession(UUID sessionId);

	boolean nameExists(UUID academicYearId, String name, UUID exceptId);

	/** Type de frais actif de cet établissement. */
	boolean feeTypeAvailable(UUID establishmentId, UUID feeTypeId);

	void insertSession(UUID establishmentId, UUID academicYearId, ExamSession session, String username, Instant at);

	void updateSession(ExamSession session, String username, Instant at);

	void deleteSession(UUID sessionId);

	boolean documentReceived(Collection<UUID> documentIds);

	List<ExamCandidate> findCandidates(UUID academicYearId, UUID sessionId);

	/** Sessions de l'année auxquelles cet élève est candidat, la plus proche d'abord. */
	List<UUID> findSessionIds(UUID establishmentId, UUID academicYearId, UUID studentId);

	Optional<ExamCandidate> findCandidate(UUID academicYearId, UUID sessionId, UUID studentId);

	/** Élèves inscrits dans la classe et pas encore candidats à cette session. */
	List<ExamCandidate.Student> findEligible(UUID establishmentId, UUID academicYearId, UUID sessionId, UUID schoolClassId);

	/** Parmi ces élèves, ceux dont l'inscription est active cette année. */
	Set<UUID> findEnrolled(UUID establishmentId, UUID academicYearId, Collection<UUID> studentIds);

	Map<UUID, List<ExamCandidate.Fee>> findFees(UUID establishmentId, UUID academicYearId, UUID sessionId);

	List<ExamCandidate.Fee> findStudentFees(UUID establishmentId, UUID academicYearId, UUID sessionId, UUID studentId);

	void insertCandidate(UUID sessionId, UUID studentId, String username, Instant at);

	boolean candidateNumberExists(UUID sessionId, String number, UUID exceptId);

	void updateCandidate(UUID sessionId, UUID candidateId, ExamCandidate.Details details, Set<UUID> documentIds, String username, Instant at);

	void deleteCandidate(UUID candidateId);
}
