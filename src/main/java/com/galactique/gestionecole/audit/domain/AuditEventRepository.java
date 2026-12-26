package com.galactique.gestionecole.audit.domain;

import java.time.Instant;

/** Un événement enregistré n'est jamais modifié ; il n'est supprimé qu'au terme de la durée de conservation. */
public interface AuditEventRepository {
	void add(AuditEvent event);

	AuditEventPage findPage(AuditEventQuery query);

	/** Retourne le nombre d'événements supprimés. */
	int deleteBefore(Instant limit);
}
