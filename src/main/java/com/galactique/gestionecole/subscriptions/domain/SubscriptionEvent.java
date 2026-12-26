package com.galactique.gestionecole.subscriptions.domain;

import java.time.Instant;
import java.util.UUID;

public record SubscriptionEvent(UUID id, UUID subscriptionId, String action, SubscriptionStatus fromStatus,
	SubscriptionStatus toStatus, String actor, String details, Instant createdAt) {
}
