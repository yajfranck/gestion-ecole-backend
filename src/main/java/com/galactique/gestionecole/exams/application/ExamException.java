package com.galactique.gestionecole.exams.application;

/** Refus métier ; le code permet au client d'expliquer la marche à suivre. */
public class ExamException extends RuntimeException {
	public enum Reason { INVALID_REQUEST, NAME_TAKEN, CANDIDATE_NUMBER_TAKEN, SESSION_HAS_CANDIDATES, DOCUMENT_RECEIVED, CANDIDATE_HAS_RESULT, FEE_TYPE_UNAVAILABLE }

	private final Reason reason;

	public ExamException(Reason reason, String message) {
		super(message);
		this.reason = reason;
	}

	public Reason reason() { return reason; }
}
