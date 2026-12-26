package com.galactique.gestionecole.subscriptions.infrastructure.web;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import com.galactique.gestionecole.guardians.application.GuardianApplicationService;
import com.galactique.gestionecole.security.application.CallerScopeService;
import com.galactique.gestionecole.subscriptions.application.SubscriptionAccessService;
import com.galactique.gestionecole.subscriptions.application.SubscriptionReadOnlyException;

/** Point de contrôle unique de la lecture seule pour toutes les écritures sous un établissement. */
@Component
public class SubscriptionReadOnlyInterceptor implements HandlerInterceptor {
	private static final Set<String> READ_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");
	/** Fermer ou rouvrir une école relève de l'opérateur (permission réservée à la plateforme), pas de l'école. */
	private static final Set<String> OPERATOR_ROUTES = Set.of("DELETE /api/v1/establishments/{establishmentId}",
		"POST /api/v1/establishments/{establishmentId}/reactivation");

	private final SubscriptionAccessService access;
	private final CallerScopeService callerScope;
	private final GuardianApplicationService guardians;

	public SubscriptionReadOnlyInterceptor(SubscriptionAccessService access, CallerScopeService callerScope,
		GuardianApplicationService guardians) {
		this.access = access;
		this.callerScope = callerScope;
		this.guardians = guardians;
	}

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
		if (READ_METHODS.contains(request.getMethod()) || OPERATOR_ROUTES.contains(request.getMethod() + " "
			+ request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE))) {
			return true;
		}
		UUID establishmentId = establishmentId(request);
		if (establishmentId == null) {
			return true;
		}
		access.refreshIfDue(establishmentId);
		// Un compte étranger à l'école garde le refus habituel : l'état de l'abonnement ne lui est pas révélé.
		if (access.isReadOnly(establishmentId) && belongsTo(request.getUserPrincipal(), establishmentId)) {
			throw new SubscriptionReadOnlyException();
		}
		return true;
	}

	private boolean belongsTo(java.security.Principal principal, UUID establishmentId) {
		return principal != null && (callerScope.hasEstablishmentAccess(principal.getName(), establishmentId)
			|| guardians.findChildren(principal.getName()).stream()
				.anyMatch(student -> establishmentId.equals(student.establishmentId())));
	}

	/** Un identifiant mal formé est rejeté ensuite par le contrôleur. */
	private static UUID establishmentId(HttpServletRequest request) {
		if (request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE) instanceof Map<?, ?> variables
			&& variables.get("establishmentId") instanceof String value) {
			try {
				return UUID.fromString(value);
			} catch (IllegalArgumentException exception) {
				return null;
			}
		}
		return null;
	}
}
