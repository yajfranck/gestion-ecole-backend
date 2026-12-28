package com.galactique.gestionecole.security.infrastructure.security;

import java.util.Iterator;
import java.util.Set;
import java.util.UUID;

import org.springframework.core.convert.converter.Converter;
import org.springframework.http.server.PathContainer;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.util.ServletRequestPathUtils;

import com.galactique.gestionecole.security.application.AuthorizationResolver;
import com.galactique.gestionecole.security.application.CallerScopeService;
import com.galactique.gestionecole.security.domain.UserAccount;

import jakarta.servlet.http.HttpServletRequest;

/** Resolves current authorities in the requested tenant before method authorization. */
@Component
public class ScopedJwtAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {
	private static final String ESTABLISHMENTS_SEGMENT = "establishments";
	private final CallerScopeService scope;
	private final AuthorizationResolver authorizations;

	public ScopedJwtAuthenticationConverter(CallerScopeService scope, AuthorizationResolver authorizations) {
		this.scope = scope;
		this.authorizations = authorizations;
	}

	@Override
	public AbstractAuthenticationToken convert(Jwt jwt) {
		UserAccount account;
		try { account = scope.requireAccount(jwt.getSubject()); }
		catch (AccessDeniedException exception) {
			throw new OAuth2AuthenticationException("invalid_token");
		}
		return new JwtAuthenticationToken(jwt, requestedPermissions(account).stream().map(SimpleGrantedAuthority::new).toList(),
			account.username());
	}

	private Set<String> requestedPermissions(UserAccount account) {
		if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
			String requestedEstablishment = requestedEstablishment(attributes.getRequest());
			if (requestedEstablishment == null) {
				return authorizations.resolve(account, null);
			}
			UUID establishmentId;
			try { establishmentId = UUID.fromString(requestedEstablishment); }
			catch (IllegalArgumentException exception) {
				// Le jeton est valide : l'identifiant mal formé est rejeté en 400 par le contrôleur, sans aucun droit.
				return Set.of();
			}
			return authorizations.resolve(account, establishmentId);
		}
		throw new OAuth2AuthenticationException("invalid_token");
	}

	/**
	 * Lit le chemin comme Spring MVC le route : segments décodés, sans paramètres de matrice. Sur l'URL brute,
	 * une lettre encodée masquerait l'établissement et donnerait les droits de toutes les écoles du compte.
	 */
	private static String requestedEstablishment(HttpServletRequest request) {
		Iterator<String> segments = ServletRequestPathUtils.parse(request).pathWithinApplication().elements().stream()
			.filter(PathContainer.PathSegment.class::isInstance)
			.map(element -> ((PathContainer.PathSegment) element).valueToMatch())
			.iterator();
		while (segments.hasNext()) {
			if (ESTABLISHMENTS_SEGMENT.equals(segments.next())) {
				return segments.hasNext() ? segments.next() : null;
			}
		}
		return null;
	}
}
