package com.galactique.gestionecole.subscriptions.domain;

import java.util.List;

public record SubscriptionPage(List<Subscription> content, int page, int size, long totalElements) {
	public SubscriptionPage {
		content = List.copyOf(content);
	}
}
