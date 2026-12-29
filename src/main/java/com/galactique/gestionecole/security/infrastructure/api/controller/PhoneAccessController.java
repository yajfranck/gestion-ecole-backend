package com.galactique.gestionecole.security.infrastructure.api.controller;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.galactique.gestionecole.audit.application.AuditRequestContext;
import com.galactique.gestionecole.security.application.AuthorizationResolver;
import com.galactique.gestionecole.security.application.PhoneAccessService;
import com.galactique.gestionecole.security.infrastructure.api.dto.TokenResponse;
import com.galactique.gestionecole.security.infrastructure.jwt.RefreshTokenService;
import com.galactique.gestionecole.security.infrastructure.security.ClientAddress;
import com.galactique.gestionecole.security.infrastructure.security.LoginGuard;
import com.galactique.gestionecole.security.infrastructure.security.PublicRequestLimiter;
import com.galactique.gestionecole.security.infrastructure.security.SecurityUserPrincipal;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/api/v1")
public class PhoneAccessController {
	public record LoginMethodsResponse(boolean phone) { }

	public record PhoneRequest(@NotBlank @Size(max = 40) String phone) { }

	public record PhoneCodeRequest(@NotBlank @Size(max = 40) String phone, @NotBlank @Size(max = 12) String code) { }

	private final PhoneAccessService phones;
	private final RefreshTokenService tokens;
	private final AuthorizationResolver authorizations;
	private final LoginGuard attempts;
	private final PublicRequestLimiter requests;

	public PhoneAccessController(PhoneAccessService phones, RefreshTokenService tokens, AuthorizationResolver authorizations, LoginGuard attempts,
		PublicRequestLimiter requests) {
		this.phones = phones;
		this.tokens = tokens;
		this.authorizations = authorizations;
		this.attempts = attempts;
		this.requests = requests;
	}

	/** Moyens de connexion à proposer en plus du mot de passe. */
	@GetMapping("/login/methods")
	public LoginMethodsResponse getLoginMethods() { return new LoginMethodsResponse(phones.available()); }

	/** Envoie un code si le numéro ouvre un compte ; la réponse est la même sinon. */
	@PostMapping("/login/phone/code")
	@ResponseStatus(HttpStatus.ACCEPTED)
	public void requestPhoneLoginCode(@Valid @RequestBody PhoneRequest request, HttpServletRequest http) {
		requests.acquire("phone-code", http);
		phones.requestLoginCode(request.phone());
	}

	@PostMapping("/login/phone")
	public ResponseEntity<TokenResponse> loginWithPhone(@Valid @RequestBody PhoneCodeRequest request, HttpServletRequest http) {
		String login = "phone:" + request.phone().replaceAll("\\D", "");
		var address = ClientAddress.of(http);
		var blockedFor = attempts.blockedFor(login, address);
		if (blockedFor.isPresent()) {
			AuditRequestContext.describe("LOGIN_BLOCKED", null);
			return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).header(HttpHeaders.RETRY_AFTER, String.valueOf(blockedFor.get().toSeconds() + 1)).build();
		}
		var account = phones.login(request.phone(), request.code());
		if (account.isEmpty()) {
			AuditRequestContext.describe("LOGIN_FAILED", null);
			attempts.recordFailure(login, address);
			return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
		}
		var principal = new SecurityUserPrincipal(account.get());
		var pair = tokens.issueFor(UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
		attempts.reset(login, address);
		AuditRequestContext.describe("LOGIN_SUCCEEDED", pair.username());
		return ResponseEntity.ok(TokenResponse.from(pair, authorizations.snapshot(pair.username())));
	}

	@GetMapping("/guardians/me/phone-access")
	@PreAuthorize("hasAuthority('can_guardian_read_children')")
	public PhoneAccessService.PhoneAccess getPhoneAccess(Authentication authentication) { return phones.find(authentication.getName()); }

	/** Envoie un code au numéro que le parent veut utiliser pour se connecter. */
	@PostMapping("/guardians/me/phone-access/code")
	@PreAuthorize("hasAuthority('can_guardian_read_children')")
	@ResponseStatus(HttpStatus.ACCEPTED)
	public void requestPhoneAccessCode(@Valid @RequestBody PhoneRequest request, Authentication authentication, HttpServletRequest http) {
		requests.acquire("phone-code", http);
		phones.requestLinkCode(authentication.getName(), request.phone());
	}

	@PutMapping("/guardians/me/phone-access")
	@PreAuthorize("hasAuthority('can_guardian_read_children')")
	public PhoneAccessService.PhoneAccess confirmPhoneAccess(@Valid @RequestBody PhoneCodeRequest request, Authentication authentication) {
		phones.confirmLink(authentication.getName(), request.phone(), request.code());
		return phones.find(authentication.getName());
	}

	@DeleteMapping("/guardians/me/phone-access")
	@PreAuthorize("hasAuthority('can_guardian_read_children')")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void removePhoneAccess(Authentication authentication) { phones.remove(authentication.getName()); }
}
