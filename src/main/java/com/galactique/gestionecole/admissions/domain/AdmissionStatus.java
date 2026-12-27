package com.galactique.gestionecole.admissions.domain;

public enum AdmissionStatus {
	/** En préparation : invisible pour l'école. */
	DRAFT,
	SUBMITTED,
	/** Dossier renvoyé au parent, qui peut de nouveau le modifier. */
	CHANGES_REQUESTED,
	REJECTED,
	/** Accepté par l'école ; le parent n'a encore aucun accès. */
	INVITED,
	/** Invitation acceptée : le parent est rattaché à l'élève. */
	JOINED,
	WITHDRAWN;

	public boolean editable() {
		return this == DRAFT || this == CHANGES_REQUESTED;
	}
}
