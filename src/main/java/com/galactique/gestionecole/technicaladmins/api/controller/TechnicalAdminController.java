package com.galactique.gestionecole.technicaladmins.api.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.galactique.gestionecole.technicaladmins.api.dto.AcceptTechnicalAdminInvitationRequest;
import com.galactique.gestionecole.technicaladmins.api.dto.CreateTechnicalAdminRequest;
import com.galactique.gestionecole.technicaladmins.api.dto.TechnicalAdminResponse;
import com.galactique.gestionecole.technicaladmins.application.TechnicalAdminService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/admin/technical-admins")
public class TechnicalAdminController {
	private final TechnicalAdminService admins;

	public TechnicalAdminController(TechnicalAdminService admins) {
		this.admins = admins;
	}

	@GetMapping
	@PreAuthorize("hasAuthority('can_technical_admin_read')")
	public List<TechnicalAdminResponse> list(Authentication authentication) {
		return admins.findAll(authentication.getName()).stream().map(TechnicalAdminResponse::from).toList();
	}

	@PostMapping
	@PreAuthorize("hasAuthority('can_technical_admin_create')")
	@ResponseStatus(HttpStatus.CREATED)
	public TechnicalAdminResponse invite(@Valid @RequestBody CreateTechnicalAdminRequest request, Authentication authentication) {
		return TechnicalAdminResponse.from(admins.invite(request.firstName(), request.lastName(), request.email(),
			authentication.getName()));
	}

	@PostMapping("/{technicalAdminId}/invitation")
	@PreAuthorize("hasAuthority('can_technical_admin_create')")
	public TechnicalAdminResponse resendInvitation(@PathVariable UUID technicalAdminId, Authentication authentication) {
		return TechnicalAdminResponse.from(admins.resendInvitation(technicalAdminId, authentication.getName()));
	}

	@PostMapping("/{technicalAdminId}/deactivation")
	@PreAuthorize("hasAuthority('can_technical_admin_update')")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void disable(@PathVariable UUID technicalAdminId, Authentication authentication) {
		admins.disable(technicalAdminId, authentication.getName());
	}

	@PostMapping("/{technicalAdminId}/reactivation")
	@PreAuthorize("hasAuthority('can_technical_admin_update')")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void reactivate(@PathVariable UUID technicalAdminId, Authentication authentication) {
		admins.reactivate(technicalAdminId, authentication.getName());
	}

	/** Route publique : le lien reçu par e-mail fait office de preuve. */
	@PostMapping("/invitations/accept")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void acceptInvitation(@Valid @RequestBody AcceptTechnicalAdminInvitationRequest request) {
		admins.acceptInvitation(request.token(), request.password());
	}
}
