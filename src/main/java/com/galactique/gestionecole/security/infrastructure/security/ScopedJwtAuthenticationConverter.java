package com.galactique.gestionecole.security.infrastructure.security;

import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.galactique.gestionecole.security.application.AuthorizationResolver;
import com.galactique.gestionecole.security.application.CallerScopeService;
import com.galactique.gestionecole.security.domain.UserAccount;

/** Resolves current authorities in the requested tenant before method authorization. */
@Component
public class ScopedJwtAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {
	private static final Pattern ESTABLISHMENT_PATH = Pattern.compile("/establishments/([^/;]+)(?:;[^/]*)?(?:/|$)");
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
			var matcher = ESTABLISHMENT_PATH.matcher(attributes.getRequest().getRequestURI());
			if (!matcher.find()) {
				return authorizations.resolve(account, null);
			}
			UUID establishmentId;
			try { establishmentId = UUID.fromString(matcher.group(1)); }
			catch (IllegalArgumentException exception) {
				// Le jeton est valide : l'identifiant mal formé est rejeté en 400 par le contrôleur, sans aucun droit.
				return Set.of();
			}
			return authorizations.resolve(account, establishmentId);
		}
		throw new OAuth2AuthenticationException("invalid_token");
	}
}
