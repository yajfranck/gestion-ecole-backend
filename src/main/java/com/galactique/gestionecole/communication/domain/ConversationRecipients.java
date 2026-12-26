package com.galactique.gestionecole.communication.domain;

import java.util.List;
import java.util.UUID;

public record ConversationRecipients(List<EmployeeRecipient> employees, List<GuardianRecipient> guardians) {
	public record EmployeeRecipient(UUID id, String name, String position) {
	}

	public record GuardianRecipient(UUID guardianId, String guardianName, UUID studentId, String studentName) {
	}

	public ConversationRecipients {
		employees = List.copyOf(employees);
		guardians = List.copyOf(guardians);
	}
}
