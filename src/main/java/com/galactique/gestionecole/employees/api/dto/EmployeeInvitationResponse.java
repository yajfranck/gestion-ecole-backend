package com.galactique.gestionecole.employees.api.dto;

import java.util.UUID;

import com.galactique.gestionecole.employees.domain.Employee;

public record EmployeeInvitationResponse(UUID employeeId, String status) {
	/** Un compte déjà existant pour cette adresse est rattaché immédiatement, sans e-mail. */
	public static EmployeeInvitationResponse from(Employee employee) {
		return new EmployeeInvitationResponse(employee.id(),
			employee.userAccountId() == null ? "INVITATION_SENT" : "ACCESS_ALREADY_ACTIVE");
	}
}
