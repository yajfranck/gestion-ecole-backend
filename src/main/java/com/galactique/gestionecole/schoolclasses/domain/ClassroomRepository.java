package com.galactique.gestionecole.schoolclasses.domain;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public interface ClassroomRepository {
	Classroom save(UUID establishmentId, UUID academicYearId, UUID schoolClassId, String code, String name, int maxStudents,
		UUID campusId);
	default Classroom save(UUID establishmentId, UUID academicYearId, UUID schoolClassId, String code, String name, int maxStudents) {
		return save(establishmentId, academicYearId, schoolClassId, code, name, maxStudents, null);
	}
	List<Classroom> findAll(UUID establishmentId, UUID academicYearId, UUID schoolClassId);
	Optional<Classroom> findById(UUID establishmentId, UUID academicYearId, UUID schoolClassId, UUID classroomId);
	Classroom update(Classroom current, String code, String name, int maxStudents, UUID campusId);
	void archive(Classroom current);
	boolean hasEnrollments(UUID classroomId);
	long countEnrollments(UUID classroomId);
	Map<UUID, ClassroomStatistics> findStatisticsByEstablishmentIdAndAcademicYearId(
		UUID establishmentId, UUID academicYearId);
	boolean hasTimetableEntries(UUID classroomId);
	/** Places occupées (inscriptions actives) par salle active de la classe pour l'année. */
	Map<UUID, Long> countOccupiedSeats(UUID establishmentId, UUID academicYearId, UUID schoolClassId);
	Optional<Classroom> findInYear(UUID establishmentId, UUID academicYearId, UUID classroomId);
}
