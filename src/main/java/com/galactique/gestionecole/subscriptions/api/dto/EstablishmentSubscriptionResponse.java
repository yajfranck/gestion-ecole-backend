package com.galactique.gestionecole.subscriptions.api.dto;

import java.util.List;

import com.galactique.gestionecole.subscriptions.application.SubscriptionApplicationService.EstablishmentSubscription;

public record EstablishmentSubscriptionResponse(SubscriptionResponse subscription, List<SaasInvoiceResponse> invoices,
	boolean readOnly, boolean dueSoon) {
	public static EstablishmentSubscriptionResponse from(EstablishmentSubscription view) {
		return new EstablishmentSubscriptionResponse(
			view.subscription() == null ? null : SubscriptionResponse.from(view.subscription()),
			view.invoices().stream().map(SaasInvoiceResponse::from).toList(), view.readOnly(), view.dueSoon());
	}
}
