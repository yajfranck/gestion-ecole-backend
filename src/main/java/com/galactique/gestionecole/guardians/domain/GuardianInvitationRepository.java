package com.galactique.gestionecole.guardians.domain;

import java.util.Optional;
import java.util.UUID;

public interface GuardianInvitationRepository {
	GuardianInvitation save(GuardianInvitation invitation);
	Optional<GuardianInvitation> findByTokenHashForUpdate(String tokenHash);
	/** Révoque les liens envoyés à une autre adresse que {@code newEmail} ; sans effet si l’adresse ne change pas. */
	void revokePendingIfEmailChanges(UUID guardianId, String newEmail);
	void markAccepted(GuardianInvitation invitation);
}