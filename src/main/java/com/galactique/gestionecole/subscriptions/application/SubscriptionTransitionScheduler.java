package com.galactique.gestionecole.subscriptions.application;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.galactique.gestionecole.subscriptions.domain.SubscriptionRepository;

@Component
public class SubscriptionTransitionScheduler {
	private static final Logger logger = LoggerFactory.getLogger(SubscriptionTransitionScheduler.class);

	private final SubscriptionRepository subscriptions;
	private final SubscriptionStateService states;

	public SubscriptionTransitionScheduler(SubscriptionRepository subscriptions, SubscriptionStateService states) {
		this.subscriptions = subscriptions;
		this.states = states;
	}

	@Scheduled(fixedDelayString = "${app.subscriptions.transitions.interval-ms:900000}",
		initialDelayString = "${app.subscriptions.transitions.initial-delay-ms:60000}")
	public void applyDueTransitions() {
		for (UUID subscriptionId : subscriptions.findIdsToRefresh()) {
			try {
				states.refresh(subscriptionId);
			} catch (RuntimeException exception) {
				// Un abonnement en échec ne bloque pas les autres ; il sera repris au prochain passage.
				logger.error("Subscription transition failed for subscription {}", subscriptionId, exception);
			}
		}
	}
}
