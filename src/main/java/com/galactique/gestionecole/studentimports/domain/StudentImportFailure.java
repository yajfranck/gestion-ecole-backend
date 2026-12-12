package com.galactique.gestionecole.studentimports.domain;

/** Cause globale d’un échec ; dans tous les cas, aucune ligne du fichier n’a été enregistrée. */
public enum StudentImportFailure {
	/** Une ou plusieurs lignes sont invalides : voir les erreurs détaillées. */
	INVALID_ROWS,
	/** Accès, licence ou ressource perdus entre le dépôt et l’exécution. */
	ACCESS_DENIED,
	/** L’application s’est arrêtée avant la fin. */
	INTERRUPTED,
	INTERNAL_ERROR
}
