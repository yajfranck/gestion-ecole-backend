package com.galactique.gestionecole.enrollments.domain;

import java.util.List;

public record ClassroomAssignmentCandidatePage(List<ClassroomAssignmentCandidate> content, int page, int size,
	long totalElements) {
	public ClassroomAssignmentCandidatePage {
		content = List.copyOf(content);
	}
}
