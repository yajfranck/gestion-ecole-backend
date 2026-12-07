package com.galactique.gestionecole.establishments.domain;

/**
 * Sous-systèmes éducatifs officiels du Cameroun. Un établissement bilingue relève des deux ; le
 * sous-système se déduit des cycles déclarés, ce qui rend impossible une combinaison incohérente
 * du genre « francophone » associé à « Form 1 ».
 */
public enum EducationSubsystem {
	FRANCOPHONE,
	ANGLOPHONE
}
