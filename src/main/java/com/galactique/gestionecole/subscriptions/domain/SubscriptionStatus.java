package com.galactique.gestionecole.subscriptions.domain;

public enum SubscriptionStatus {
	TRIAL,
	PENDING_PAYMENT,
	ACTIVE,
	PAST_DUE,
	SUSPENDED,
	CANCELLED,
	EXPIRED;

	/** Un abonnement terminé peut être remplacé par un nouveau. */
	public boolean terminated() {
		return this == CANCELLED || this == EXPIRED;
	}

	/** L'école consulte et exporte ses données sans pouvoir les modifier. */
	public boolean readOnly() {
		return this == SUSPENDED || terminated();
	}
}
