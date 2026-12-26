package com.galactique.gestionecole.subscriptions.api.dto;

import java.time.Instant;
import java.util.UUID;

import com.galactique.gestionecole.subscriptions.domain.SubscriptionEvent;
import com.galactique.gestionecole.subscriptions.domain.SubscriptionStatus;

public record SubscriptionEventResponse(UUID id, String action, SubscriptionStatus fromStatus, SubscriptionStatus toStatus,
	String actor, String details, Instant createdAt) {
	public static SubscriptionEventResponse from(SubscriptionEvent event) {
		return new SubscriptionEventResponse(event.id(), event.action(), event.fromStatus(), event.toStatus(), event.actor(),
			event.details(), event.createdAt());
	}
}
