package com.galactique.gestionecole.attendance.application;

/** Une demande couvre déjà la période, ou l'école a déjà répondu. */
public class AbsenceJustificationConflictException extends RuntimeException {
	public enum Reason { OVERLAPPING_REQUEST, ALREADY_REVIEWED }

	private final Reason reason;

	public AbsenceJustificationConflictException(Reason reason) {
		super(reason == Reason.OVERLAPPING_REQUEST ? "A request already covers part of this period"
			: "This request has already been reviewed");
		this.reason = reason;
	}

	public Reason reason() { return reason; }
}
