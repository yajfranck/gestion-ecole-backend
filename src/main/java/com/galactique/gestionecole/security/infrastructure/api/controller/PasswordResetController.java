package com.galactique.gestionecole.security.infrastructure.api.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.galactique.gestionecole.audit.application.AuditRequestContext;
import com.galactique.gestionecole.security.application.PasswordResetService;
import com.galactique.gestionecole.security.infrastructure.api.dto.ConfirmPasswordResetRequest;
import com.galactique.gestionecole.security.infrastructure.api.dto.PasswordResetRequest;
import com.galactique.gestionecole.security.infrastructure.security.ClientAddress;
import com.galactique.gestionecole.security.infrastructure.security.LoginGuard;
import com.galactique.gestionecole.security.infrastructure.security.PublicRequestLimiter;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

/** Routes publiques : mot de passe oublié. */
@RestController
@RequestMapping("/api/v1/password-resets")
public class PasswordResetController {
	private final PasswordResetService resets;
	private final PublicRequestLimiter limiter;
	private final LoginGuard loginGuard;

	public PasswordResetController(PasswordResetService resets, PublicRequestLimiter limiter, LoginGuard loginGuard) {
		this.resets = resets;
		this.limiter = limiter;
		this.loginGuard = loginGuard;
	}

	/** Répond de la même façon que l'adresse ait un compte ou non. */
	@PostMapping
	@ResponseStatus(HttpStatus.ACCEPTED)
	public void requestPasswordReset(@Valid @RequestBody PasswordResetRequest request, HttpServletRequest http) {
		limiter.acquire("password-reset", http);
		resets.request(request.email());
	}

	/** Remplace le mot de passe, ferme les sessions ouvertes et lève le blocage dû aux échecs de connexion. */
	@PostMapping("/confirm")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void confirmPasswordReset(@Valid @RequestBody ConfirmPasswordResetRequest request, HttpServletRequest http) {
		String username = resets.confirm(request.token(), request.password());
		loginGuard.reset(username, ClientAddress.of(http));
		AuditRequestContext.describe("CONFIRM_PASSWORD_RESET", username);
	}
}
