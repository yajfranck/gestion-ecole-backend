package com.galactique.gestionecole.enrollments.api.dto;

import java.util.List;
import java.util.UUID;

import com.galactique.gestionecole.enrollments.application.ClassroomAssignmentApplicationService;

public record ClassroomAssignmentResponse(UUID schoolClassId, UUID classroomId, int assignedCount,
	int unchangedCount, long occupiedSeats, long remainingSeats, List<Entry> assignments) {

	public record Entry(UUID studentId, UUID enrollmentId, UUID previousClassroomId, String status) {
	}

	public static ClassroomAssignmentResponse from(ClassroomAssignmentApplicationService.AssignmentResult result) {
		return new ClassroomAssignmentResponse(result.schoolClassId(), result.classroomId(), result.assignedCount(),
			result.unchangedCount(), result.occupiedSeats(), result.remainingSeats(), result.assignments().stream()
				.map(entry -> new Entry(entry.studentId(), entry.enrollmentId(), entry.previousClassroomId(),
					entry.status().name()))
				.toList());
	}
}
