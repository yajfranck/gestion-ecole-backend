package com.galactique.gestionecole.communication.domain;

import java.util.Set;
import java.util.UUID;

/** Côté depuis lequel un compte lit ses conversations, et écoles où ce côté lui est ouvert. */
public record ConversationViewer(Side side, UUID accountId, Set<UUID> schools) {
	public enum Side { SCHOOL, GUARDIAN }

	public ConversationViewer {
		schools = Set.copyOf(schools);
	}

	public boolean fromSchool() {
		return side == Side.SCHOOL;
	}
}
