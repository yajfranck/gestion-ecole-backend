package com.galactique.gestionecole.employees.domain;

import java.util.Optional;

public interface EmployeeInvitationRepository {
	EmployeeInvitation save(EmployeeInvitation invitation);

	Optional<EmployeeInvitation> findByTokenHashForUpdate(String tokenHash);

	void markAccepted(EmployeeInvitation invitation);

	/** Rend inutilisables les liens déjà envoyés et non acceptés. */
	void revokePending(java.util.UUID employeeId);

	/** Après l'envoi de {@code sent}, rend inutilisables les liens plus anciens. */
	void revokePendingBefore(EmployeeInvitation sent);

	void delete(java.util.UUID invitationId);
}
