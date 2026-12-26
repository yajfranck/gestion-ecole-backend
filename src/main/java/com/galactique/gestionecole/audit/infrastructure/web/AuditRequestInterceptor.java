package com.galactique.gestionecole.audit.infrastructure.web;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import com.galactique.gestionecole.audit.application.AuditRequestContext;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** Retient le gestionnaire et l'appelant, disponibles seulement pendant le traitement par Spring MVC. */
class AuditRequestInterceptor implements HandlerInterceptor {
	static final String HANDLER = AuditRequestInterceptor.class.getName() + ".handler";

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
		if (handler instanceof HandlerMethod) {
			request.setAttribute(HANDLER, handler);
			Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
			if (authentication != null && authentication.isAuthenticated()
				&& !(authentication instanceof AnonymousAuthenticationToken)) {
				request.setAttribute(AuditRequestContext.ACTOR, authentication.getName());
			}
		}
		return true;
	}
}
