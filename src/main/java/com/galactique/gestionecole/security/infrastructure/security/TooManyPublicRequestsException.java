package com.galactique.gestionecole.security.infrastructure.security;

import java.time.Duration;

public class TooManyPublicRequestsException extends RuntimeException {
	private final transient Duration retryAfter;

	public TooManyPublicRequestsException(Duration retryAfter) {
		super("Too many requests from this address");
		this.retryAfter = retryAfter;
	}

	public Duration retryAfter() {
		return retryAfter;
	}
}
