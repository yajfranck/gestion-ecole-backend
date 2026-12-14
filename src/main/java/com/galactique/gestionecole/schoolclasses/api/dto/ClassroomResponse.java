package com.galactique.gestionecole.schoolclasses.api.dto;

import java.time.Instant;
import java.util.UUID;

import com.galactique.gestionecole.schoolclasses.domain.Classroom;

/**
 * {@code occupiedSeats} compte les inscriptions actives de la salle ; {@code remainingSeats} vaut
 * {@code max(0, maxStudents - occupiedSeats)}. Les deux restent nuls quand l'occupation n'est pas
 * calculée, comme dans la prévisualisation de reprise d'année.
 */
public record ClassroomResponse(UUID id, UUID establishmentId, UUID academicYearId, UUID schoolClassId,
	String code, String name, int maxStudents, boolean enabled, Instant createdAt, Instant updatedAt,
	Long occupiedSeats, Long remainingSeats) {
	public static ClassroomResponse from(Classroom classroom) {
		return new ClassroomResponse(classroom.id(), classroom.establishmentId(), classroom.academicYearId(),
			classroom.schoolClassId(), classroom.code(), classroom.name(), classroom.maxStudents(), classroom.enabled(),
			classroom.createdAt(), classroom.updatedAt(), null, null);
	}

	public static ClassroomResponse from(Classroom classroom, long occupiedSeats) {
		return new ClassroomResponse(classroom.id(), classroom.establishmentId(), classroom.academicYearId(),
			classroom.schoolClassId(), classroom.code(), classroom.name(), classroom.maxStudents(), classroom.enabled(),
			classroom.createdAt(), classroom.updatedAt(), occupiedSeats,
			Math.max(0, classroom.maxStudents() - occupiedSeats));
	}
}
