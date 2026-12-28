package com.galactique.gestionecole.admissions.api.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.galactique.gestionecole.admissions.api.dto.ConfirmParentRegistrationRequest;
import com.galactique.gestionecole.admissions.api.dto.ParentRegistrationRequest;
import com.galactique.gestionecole.admissions.application.ParentRegistrationService;

import jakarta.validation.Valid;

/** Routes publiques : création d'un compte parent. */
@RestController
@RequestMapping("/api/v1/parent-registrations")
public class ParentRegistrationController {
	private final ParentRegistrationService registrations;

	public ParentRegistrationController(ParentRegistrationService registrations) {
		this.registrations = registrations;
	}

	/** Répond de la même façon si l'adresse est déjà connue. */
	@PostMapping
	@ResponseStatus(HttpStatus.ACCEPTED)
	public void registerParent(@Valid @RequestBody ParentRegistrationRequest request) {
		registrations.register(request.firstName(), request.lastName(), request.email(), request.phone());
	}

	@PostMapping("/confirm")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void confirmParentRegistration(@Valid @RequestBody ConfirmParentRegistrationRequest request) {
		registrations.confirm(request.token(), request.password());
	}
}
