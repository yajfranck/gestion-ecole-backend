package com.galactique.gestionecole.security.infrastructure.api.dto;

import com.galactique.gestionecole.security.application.AuthorizationSnapshot;

public record TokenResponse(
	String accessToken,
	String tokenType,
	long expiresIn,
	String refreshToken,
	long refreshExpiresIn,
	AuthorizationSnapshot authorization) {
}
