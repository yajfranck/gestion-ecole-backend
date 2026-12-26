package com.galactique.gestionecole.audit.domain;

public enum AuditOutcome {
	SUCCESS,
	/** Authentification, permission, licence, périmètre ou limitation : 401, 403 et 429. */
	DENIED,
	FAILED;

	public static AuditOutcome fromStatus(int status) {
		if (status == 401 || status == 403 || status == 429) {
			return DENIED;
		}
		return status < 400 ? SUCCESS : FAILED;
	}
}
