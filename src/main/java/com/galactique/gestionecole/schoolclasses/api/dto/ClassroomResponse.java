package com.galactique.gestionecole.schoolclasses.api.dto;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import com.galactique.gestionecole.schoolclasses.domain.Classroom;

/**
 * {@code occupiedSeats} compte les inscriptions actives de la salle ; {@code remainingSeats} vaut
 * {@code max(0, maxStudents - occupiedSeats)}. Les deux restent nuls quand l'occupation n'est pas
 * calculée, comme dans la prévisualisation de reprise d'année.
 */
public record ClassroomResponse(UUID id, UUID establishmentId, UUID academicYearId, UUID schoolClassId,
	String code, String name, int maxStudents, boolean enabled, Instant createdAt, Instant updatedAt,
	Long occupiedSeats, Long remainingSeats, UUID campusId, String campusName) {
	public static ClassroomResponse from(Classroom classroom, Map<UUID, String> campusNames) {
		return new ClassroomResponse(classroom.id(), classroom.establishmentId(), classroom.academicYearId(),
			classroom.schoolClassId(), classroom.code(), classroom.name(), classroom.maxStudents(), classroom.enabled(),
			classroom.createdAt(), classroom.updatedAt(), null, null, classroom.campusId(),
			campusName(classroom, campusNames));
	}

	public static ClassroomResponse from(Classroom classroom, long occupiedSeats, Map<UUID, String> campusNames) {
		return new ClassroomResponse(classroom.id(), classroom.establishmentId(), classroom.academicYearId(),
			classroom.schoolClassId(), classroom.code(), classroom.name(), classroom.maxStudents(), classroom.enabled(),
			classroom.createdAt(), classroom.updatedAt(), occupiedSeats,
			Math.max(0, classroom.maxStudents() - occupiedSeats), classroom.campusId(), campusName(classroom, campusNames));
	}

	private static String campusName(Classroom classroom, Map<UUID, String> campusNames) {
		return classroom.campusId() == null ? null : campusNames.get(classroom.campusId());
	}
}
