package com.galactique.gestionecole.establishments.domain;

/**
 * Cycles scolaires du Cameroun, dans ses deux sous-systèmes officiels. Chaque cycle porte son
 * sous-système : un établissement bilingue cumule par exemple COLLEGE et SECONDARY, et aucune
 * combinaison incohérente n’est représentable. Un groupe scolaire se décrit par le cumul de
 * cycles plutôt que par une valeur dédiée.
 */
public enum EstablishmentType {
	MATERNELLE(EducationSubsystem.FRANCOPHONE),
	PRIMAIRE(EducationSubsystem.FRANCOPHONE),
	COLLEGE(EducationSubsystem.FRANCOPHONE),
	LYCEE(EducationSubsystem.FRANCOPHONE),
	NURSERY(EducationSubsystem.ANGLOPHONE),
	PRIMARY(EducationSubsystem.ANGLOPHONE),
	SECONDARY(EducationSubsystem.ANGLOPHONE),
	HIGH_SCHOOL(EducationSubsystem.ANGLOPHONE);

	private final EducationSubsystem subsystem;

	EstablishmentType(EducationSubsystem subsystem) {
		this.subsystem = subsystem;
	}

	public EducationSubsystem subsystem() {
		return subsystem;
	}
}
