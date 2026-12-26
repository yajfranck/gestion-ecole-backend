package com.galactique.gestionecole.audit.infrastructure.web;

import java.io.IOException;
import java.time.Clock;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;

import com.galactique.gestionecole.audit.application.AuditRecorder;
import com.galactique.gestionecole.audit.application.AuditRequestContext;
import com.galactique.gestionecole.audit.domain.AuditEvent;
import com.galactique.gestionecole.audit.domain.AuditOutcome;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Journalise les écritures de l'API. Placé avant la chaîne de sécurité, le filtre connaît le code HTTP définitif,
 * refus compris, et s'exécute après la fin de la transaction auditée. Une requête qui n'atteint aucun point d'entrée
 * (jeton absent ou expiré, route inconnue) n'est pas journalisée : elle permettrait de remplir la base sans compte.
 */
class AuditRequestFilter extends OncePerRequestFilter {
	private static final Set<String> WRITES = Set.of("POST", "PUT", "PATCH", "DELETE");
	private static final String API = "/api/v1/";
	/** Renouvellement technique du jeton d'une session déjà journalisée à la connexion. */
	private static final String REFRESH = API + "refresh";
	private static final Pattern PERMISSION = Pattern.compile("can_([a-z0-9_]+)");
	private static final Pattern IDENTIFIER = Pattern.compile(
		"[0-9]{1,19}|[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
	private static final Pattern LAST_VARIABLE = Pattern.compile("\\{([^/}]+)}(?!.*\\{)");

	private final AuditRecorder recorder;
	private final Clock clock;

	AuditRequestFilter(AuditRecorder recorder, Clock clock) {
		this.recorder = recorder;
		this.clock = clock;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return !WRITES.contains(request.getMethod());
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
		throws ServletException, IOException {
		String requestId = UUID.randomUUID().toString();
		response.setHeader("X-Request-Id", requestId);
		boolean completed = false;
		try {
			chain.doFilter(request, response);
			completed = true;
		} finally {
			// Une exception non traitée devient une réponse 500, écrite plus tard par le conteneur.
			record(request, completed ? response.getStatus() : HttpServletResponse.SC_INTERNAL_SERVER_ERROR, requestId);
		}
	}

	private void record(HttpServletRequest request, int status, String requestId) {
		if (!(request.getAttribute(AuditRequestInterceptor.HANDLER) instanceof HandlerMethod handler)
			|| !(request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE) instanceof String route)
			|| !route.startsWith(API) || route.equals(REFRESH)) {
			return;
		}
		String action = (String) request.getAttribute(AuditRequestContext.ACTION);
		recorder.record(new AuditEvent(UUID.randomUUID(), clock.instant(), establishmentId(request), null,
			(String) request.getAttribute(AuditRequestContext.ACTOR), action == null ? action(handler) : action,
			request.getMethod(), route, resourceId(request, route), status, AuditOutcome.fromStatus(status), requestId));
	}

	/** Première permission exigée, par exemple {@code can_student_update} → {@code STUDENT_UPDATE}. */
	private static String action(HandlerMethod handler) {
		PreAuthorize authorization = handler.getMethodAnnotation(PreAuthorize.class);
		Matcher permission = PERMISSION.matcher(authorization == null ? "" : authorization.value());
		return (permission.find() ? permission.group(1)
			: handler.getMethod().getName().replaceAll("([a-z0-9])([A-Z])", "$1_$2")).toUpperCase(Locale.ROOT);
	}

	private static UUID establishmentId(HttpServletRequest request) {
		String value = variables(request).get("establishmentId");
		return value != null && value.length() == 36 && IDENTIFIER.matcher(value).matches() ? UUID.fromString(value) : null;
	}

	/**
	 * Dernier identifiant de la route, hors établissement et année qui ne font que situer la ressource. Seuls un UUID ou
	 * un nombre sont conservés : un code libre pourrait contenir une donnée saisie.
	 */
	private static String resourceId(HttpServletRequest request, String route) {
		Matcher last = LAST_VARIABLE.matcher(route);
		if (!last.find()) {
			return null;
		}
		String name = last.group(1);
		boolean context = name.equals("establishmentId") || name.equals("academicYearId");
		if (context && !route.endsWith("}")) {
			return null;
		}
		String value = variables(request).get(name);
		return value != null && IDENTIFIER.matcher(value).matches() ? value : null;
	}

	@SuppressWarnings("unchecked")
	private static Map<String, String> variables(HttpServletRequest request) {
		return request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE) instanceof Map<?, ?> variables
			? (Map<String, String>) variables : Map.of();
	}
}
