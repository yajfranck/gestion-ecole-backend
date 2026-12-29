package com.galactique.gestionecole.tuition.application;

/** Refus de clôture dont le code est expliqué à l'utilisateur. */
public class CashClosingException extends RuntimeException {
	public enum Reason {
		NOTHING_TO_CLOSE("There is no movement to close"),
		CASH_MOVED("The cash desk received or returned money since the amounts were displayed"),
		DIFFERENCE_COMMENT_REQUIRED("A comment is required when the counted amount differs from the expected amount"),
		SELF_VERIFICATION("Another person must countersign the closing"),
		ALREADY_VERIFIED("The closing is already countersigned");

		private final String message;

		Reason(String message) { this.message = message; }
	}

	private final Reason reason;

	public CashClosingException(Reason reason) {
		super(reason.message);
		this.reason = reason;
	}

	public Reason reason() { return reason; }
}
