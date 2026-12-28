package com.galactique.gestionecole.guardians.domain;

import java.util.Optional;
import java.util.UUID;

public interface GuardianInvitationRepository {
	GuardianInvitation save(GuardianInvitation invitation);
	Optional<GuardianInvitation> findByTokenHashForUpdate(String tokenHash);
	/** Révoque les liens envoyés à une autre adresse que {@code newEmail} ; sans effet si l’adresse ne change pas. */
	void revokePendingIfEmailChanges(UUID guardianId, String newEmail);
	/** Révoque tous les liens non utilisés du tuteur. */
	void revokePending(UUID guardianId);
	void markAccepted(GuardianInvitation invitation);

	/** Après l'envoi de {@code sent}, rend inutilisables les liens plus anciens. */
	void revokePendingBefore(GuardianInvitation sent);

	void delete(UUID invitationId);
}
