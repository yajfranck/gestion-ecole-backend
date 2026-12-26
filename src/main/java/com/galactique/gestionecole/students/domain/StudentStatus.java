package com.galactique.gestionecole.students.domain;

/** État du dossier. {@code ARCHIVED} équivaut à une fiche désactivée. */
public enum StudentStatus {
	PRE_REGISTERED,
	ACTIVE,
	TRANSFERRED,
	LEFT,
	ARCHIVED
}
