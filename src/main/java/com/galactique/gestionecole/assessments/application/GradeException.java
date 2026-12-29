package com.galactique.gestionecole.assessments.application;

/** Refus métier ; le code permet au client d'expliquer la marche à suivre. */
public class GradeException extends RuntimeException {
	public enum Reason {
		INVALID_REQUEST(false), GRADES_PUBLISHED(true), SCORES_CHANGED(true), NOTHING_TO_PUBLISH(true), NOT_YOUR_SUBJECT(false);

		private final boolean conflict;

		Reason(boolean conflict) { this.conflict = conflict; }

		public boolean conflict() { return conflict; }
	}

	private final Reason reason;

	public GradeException(Reason reason, String message) {
		super(message);
		this.reason = reason;
	}

	static GradeException invalid(String message) { return new GradeException(Reason.INVALID_REQUEST, message); }

	public Reason reason() { return reason; }
}
