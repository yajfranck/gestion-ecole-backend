package com.galactique.gestionecole.guardians.application;

/** Modification d’identité ou renvoi d’invitation refusé ; {@code reason} est exposé comme code stable au client. */
public class GuardianIdentityConflictException extends RuntimeException {
	public enum Reason {
		GUARDIAN_SHARED("This guardian is linked to a student of another establishment; their name and email cannot be changed here"),
		GUARDIAN_EMAIL_LOCKED("This guardian already has an account; their email is their login and cannot be changed here"),
		GUARDIAN_EMAIL_IN_USE("This email already belongs to another guardian or account; unlink this guardian and link that person instead"),
		GUARDIAN_ACCESS_ACTIVE("This guardian already has an active access; no invitation is needed"),
		GUARDIAN_EMAIL_MISSING("This guardian has no email address; add one to send the invitation"),
		GUARDIAN_PHONE_MISSING("This guardian has no usable mobile phone number");

		private final String detail;

		Reason(String detail) {
			this.detail = detail;
		}
	}

	private final Reason reason;

	public GuardianIdentityConflictException(Reason reason) {
		super(reason.detail);
		this.reason = reason;
	}

	public Reason reason() {
		return reason;
	}
}
