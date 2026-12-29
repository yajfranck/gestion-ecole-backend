package com.galactique.gestionecole.security.infrastructure.api.dto;

import com.galactique.gestionecole.security.infrastructure.jwt.IssuedTokenPair;
import com.galactique.gestionecole.security.application.AuthorizationSnapshot;

public record TokenResponse(
	String accessToken,
	String tokenType,
	long expiresIn,
	String refreshToken,
	long refreshExpiresIn,
	AuthorizationSnapshot authorization) {
	public static TokenResponse from(IssuedTokenPair pair, AuthorizationSnapshot authorization) {
		return new TokenResponse(pair.accessToken().value(), "Bearer", pair.accessToken().expiresInSeconds(), pair.refreshToken(),
			pair.refreshExpiresInSeconds(), authorization);
	}
}
