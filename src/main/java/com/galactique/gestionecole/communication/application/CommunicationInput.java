package com.galactique.gestionecole.communication.application;

final class CommunicationInput {
	private static final int MAX_PAGE_SIZE = 100;

	private CommunicationInput() {
	}

	static String required(String value, String field, int maxLength) {
		if (value == null || value.isBlank() || value.strip().length() > maxLength) {
			throw new CommunicationValidationException(field + " is required and must not exceed " + maxLength + " characters");
		}
		return value.strip();
	}

	static void requirePage(int page, int size) {
		if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
			throw new CommunicationValidationException("page must be non-negative and size must be between 1 and 100");
		}
	}
}
