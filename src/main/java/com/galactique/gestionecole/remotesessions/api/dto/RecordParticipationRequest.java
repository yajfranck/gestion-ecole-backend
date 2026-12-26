package com.galactique.gestionecole.remotesessions.api.dto;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import com.galactique.gestionecole.remotesessions.application.RemoteSessionValidationException;
import com.galactique.gestionecole.remotesessions.domain.ParticipationStatus;
import com.galactique.gestionecole.remotesessions.domain.StudentParticipation;

public record RecordParticipationRequest(List<Entry> entries) {
	public record Entry(UUID studentId, ParticipationStatus status) {
	}

	public List<StudentParticipation> toDomain() {
		if (entries == null || entries.stream().anyMatch(Objects::isNull)) {
			throw new RemoteSessionValidationException("entries is required and must not contain null");
		}
		return entries.stream().map(entry -> new StudentParticipation(entry.studentId(), null, null, entry.status())).toList();
	}
}
