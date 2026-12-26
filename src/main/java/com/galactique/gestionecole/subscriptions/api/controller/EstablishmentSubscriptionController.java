package com.galactique.gestionecole.subscriptions.api.controller;

import java.util.UUID;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.galactique.gestionecole.subscriptions.api.dto.EstablishmentSubscriptionResponse;
import com.galactique.gestionecole.subscriptions.application.SubscriptionApplicationService;

@RestController
public class EstablishmentSubscriptionController {
	private final SubscriptionApplicationService subscriptions;

	public EstablishmentSubscriptionController(SubscriptionApplicationService subscriptions) {
		this.subscriptions = subscriptions;
	}

	@GetMapping("/api/v1/establishments/{establishmentId}/subscription")
	@PreAuthorize("hasAuthority('can_subscription_read')")
	public EstablishmentSubscriptionResponse get(@PathVariable UUID establishmentId, Authentication authentication) {
		return EstablishmentSubscriptionResponse.from(
			subscriptions.findForEstablishment(establishmentId, authentication.getName()));
	}
}
