package com.galactique.gestionecole.audit.application;

import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/** Précise l'événement de la requête en cours quand le gestionnaire ou le contexte de sécurité ne suffisent pas. */
public final class AuditRequestContext {
	public static final String ACTION = AuditRequestContext.class.getName() + ".action";
	public static final String ACTOR = AuditRequestContext.class.getName() + ".actor";

	private AuditRequestContext() {
	}

	/** {@code actor} n'est renseigné que pour un compte vérifié, jamais avec un identifiant seulement saisi. */
	public static void describe(String action, String actor) {
		RequestAttributes request = RequestContextHolder.getRequestAttributes();
		if (request != null) {
			request.setAttribute(ACTION, action, RequestAttributes.SCOPE_REQUEST);
			request.setAttribute(ACTOR, actor, RequestAttributes.SCOPE_REQUEST);
		}
	}
}
