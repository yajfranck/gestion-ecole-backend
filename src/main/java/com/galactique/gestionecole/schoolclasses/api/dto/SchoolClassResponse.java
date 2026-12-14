package com.galactique.gestionecole.schoolclasses.api.dto;

import java.time.Instant;
import java.util.UUID;

import com.galactique.gestionecole.schoolclasses.domain.ClassroomStatistics;
import com.galactique.gestionecole.schoolclasses.domain.SchoolClass;

public record SchoolClassResponse(UUID id, UUID establishmentId, String code, String name,
	String series, boolean enabled, Instant createdAt, Instant updatedAt, long classroomCount, long totalCapacity,
	long enrolledStudentCount, long unassignedStudentCount) {
	public static SchoolClassResponse from(SchoolClass schoolClass) {
		return from(schoolClass, ClassroomStatistics.empty());
	}

	public static SchoolClassResponse from(SchoolClass schoolClass, ClassroomStatistics statistics) {
		return new SchoolClassResponse(schoolClass.id(), schoolClass.establishmentId(),
			schoolClass.code(), schoolClass.name(), schoolClass.series(), schoolClass.enabled(),
			schoolClass.createdAt(), schoolClass.updatedAt(), statistics.classroomCount(), statistics.totalCapacity(),
			statistics.enrolledStudentCount(), statistics.unassignedStudentCount());
	}
}
