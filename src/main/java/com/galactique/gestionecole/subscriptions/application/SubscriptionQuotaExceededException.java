package com.galactique.gestionecole.subscriptions.application;

public class SubscriptionQuotaExceededException extends RuntimeException {
	public static final String CODE = "SUBSCRIPTION_QUOTA_EXCEEDED";

	public enum Resource { ACTIVE_STUDENTS, STAFF, CAMPUSES }

	private final Resource resource;
	private final int limit;
	private final long used;

	public SubscriptionQuotaExceededException(Resource resource, int limit, long used) {
		super("The subscription quota is exceeded: " + resource);
		this.resource = resource;
		this.limit = limit;
		this.used = used;
	}

	public Resource resource() {
		return resource;
	}

	public int limit() {
		return limit;
	}

	public long used() {
		return used;
	}
}
