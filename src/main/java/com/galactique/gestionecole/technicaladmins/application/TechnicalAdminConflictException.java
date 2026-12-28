package com.galactique.gestionecole.technicaladmins.application;

public class TechnicalAdminConflictException extends RuntimeException {
	public enum Reason {
		EMAIL_ALREADY_USED("This email address already belongs to an account or a technical administrator"),
		ALREADY_ACTIVATED("The technical administrator already has an account"),
		INVALID_STATE("The technical administrator is not in the expected state");

		private final String message;

		Reason(String message) {
			this.message = message;
		}
	}

	private final Reason reason;

	public TechnicalAdminConflictException(Reason reason) {
		super(reason.message);
		this.reason = reason;
	}

	public Reason reason() {
		return reason;
	}
}
