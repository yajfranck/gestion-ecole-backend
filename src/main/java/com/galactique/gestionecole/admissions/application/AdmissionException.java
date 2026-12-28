package com.galactique.gestionecole.admissions.application;

/** Refus expliqué au client par un code stable. */
public class AdmissionException extends RuntimeException {
	public enum Reason {
		/** Requête invalide. */
		INVALID_REQUEST(false), INVALID_DOCUMENT(false), DOCUMENT_TYPE_UNKNOWN(false), FILE_REQUIRED(false), CLASS_REQUIRED(false),
		/** État incompatible. */
		SCHOOL_CLOSED(true), TOO_MANY_REQUESTS(true), DUPLICATE_REQUEST(true), STATUS_CHANGED(true),
		TOO_MANY_DOCUMENTS(true), STORAGE_LIMIT(true), DOCUMENTS_MISSING(true), CLASS_UNAVAILABLE(true), FIRST_FEE_UNPAID(true);

		private final boolean conflict;

		Reason(boolean conflict) {
			this.conflict = conflict;
		}

		public boolean conflict() {
			return conflict;
		}
	}

	private final Reason reason;

	public AdmissionException(Reason reason, String message) {
		super(message);
		this.reason = reason;
	}

	public Reason reason() {
		return reason;
	}
}
