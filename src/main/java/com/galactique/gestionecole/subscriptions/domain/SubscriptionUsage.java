package com.galactique.gestionecole.subscriptions.domain;

public record SubscriptionUsage(long activeStudents, long staff, long campuses) {
	public static final SubscriptionUsage NONE = new SubscriptionUsage(0, 0, 0);
}
