package com.galactique.gestionecole.enrollments.domain;

import java.util.List;
import java.util.UUID;

/** Lectures bornées à l'établissement et à l'année pour le rattachement d'élèves à une salle. */
public interface ClassroomAssignmentCandidateRepository {
	/**
	 * Inscriptions actives de la classe dont l'élève est actif, triées par nom, prénom puis numéro.
	 *
	 * @param search texte déjà normalisé, ou null pour ne pas filtrer
	 * @param classroomId salle des élèves, ou null pour ne pas filtrer
	 */
	ClassroomAssignmentCandidatePage findClassCandidates(UUID establishmentId, UUID academicYearId, UUID schoolClassId,
		String search, boolean withoutClassroomOnly, UUID classroomId, int page, int size);

	/** Élèves actifs demandés, avec leur éventuelle inscription active de l'année, quelle que soit sa classe. */
	List<ClassroomAssignmentCandidate> findStudents(UUID establishmentId, UUID academicYearId, List<UUID> studentIds);
}
