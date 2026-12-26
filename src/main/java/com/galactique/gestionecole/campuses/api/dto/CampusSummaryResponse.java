package com.galactique.gestionecole.campuses.api.dto;

import java.util.UUID;

import com.galactique.gestionecole.campuses.domain.CampusSummary;

public record CampusSummaryResponse(UUID campusId, String campusName, long classroomCount, Long capacity,
	long enrolledCount) {
	public static CampusSummaryResponse from(CampusSummary summary) {
		return new CampusSummaryResponse(summary.campusId(), summary.campusName(), summary.classroomCount(),
			summary.capacity(), summary.enrolledCount());
	}
}
