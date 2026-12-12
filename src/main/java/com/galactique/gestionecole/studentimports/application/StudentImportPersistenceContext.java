package com.galactique.gestionecole.studentimports.application;

/** Allège la mémoire de travail de la persistance pendant un import, sans valider la transaction en cours. */
public interface StudentImportPersistenceContext {
	/** Écrit les modifications en attente puis détache les entités déjà enregistrées. */
	void flushAndClear();
}
