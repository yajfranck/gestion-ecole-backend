package com.galactique.gestionecole.subscriptions.application;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.galactique.gestionecole.subscriptions.domain.SubscriptionLifecycle;
import com.galactique.gestionecole.subscriptions.domain.SubscriptionRepository;
import com.galactique.gestionecole.subscriptions.domain.SubscriptionStatus;

/** Lecture seule d'une école, évaluée à la date du jour même si la tâche planifiée n'est pas encore passée. */
@Service
public class SubscriptionAccessService {
	private static final Logger logger = LoggerFactory.getLogger(SubscriptionAccessService.class);

	private final SubscriptionRepository subscriptions;
	private final SubscriptionStateService states;
	private final SubscriptionCalendar calendar;

	public SubscriptionAccessService(SubscriptionRepository subscriptions, SubscriptionStateService states,
		SubscriptionCalendar calendar) {
		this.subscriptions = subscriptions;
		this.states = states;
		this.calendar = calendar;
	}

	public boolean isReadOnly(UUID establishmentId) {
		var latest = subscriptions.findLatest(establishmentId);
		if (latest.isEmpty()) {
			return false;
		}
		var subscription = latest.get();
		SubscriptionStatus status = SubscriptionLifecycle.statusOn(subscription,
			subscriptions.findInvoices(subscription.id()), calendar.today());
		return SubscriptionLifecycle.readOnly(subscription, status, subscriptions.hasEarlier(subscription));
	}

	public void requireWritable(UUID establishmentId) {
		if (isReadOnly(establishmentId)) {
			throw new SubscriptionReadOnlyException();
		}
	}

	/** Applique les transitions dues avant une écriture ; un échec est tracé et laissé à la tâche planifiée. */
	public void refreshIfDue(UUID establishmentId) {
		subscriptions.findLatest(establishmentId).ifPresent(subscription -> {
			var invoices = subscriptions.findInvoices(subscription.id());
			var status = SubscriptionLifecycle.statusOn(subscription, invoices, calendar.today());
			if (status == subscription.status()
				&& SubscriptionLifecycle.licenseExpected(subscription, status, calendar.today()) == subscription.licenseOpen()) {
				return;
			}
			try {
				states.refresh(subscription.id());
			} catch (RuntimeException exception) {
				logger.error("Subscription transition failed for subscription {}", subscription.id(), exception);
			}
		});
	}
}
