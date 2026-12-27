package com.galactique.gestionecole.modules.api.controller;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.galactique.gestionecole.modules.api.dto.SchoolModulesResponse;
import com.galactique.gestionecole.modules.api.dto.UpdateSchoolModulesRequest;
import com.galactique.gestionecole.modules.application.SchoolModuleService;
import com.galactique.gestionecole.shared.api.dto.PageResponse;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/admin/establishment-modules")
public class SchoolModuleController {
	private final SchoolModuleService modules;

	public SchoolModuleController(SchoolModuleService modules) {
		this.modules = modules;
	}

	@GetMapping
	@PreAuthorize("hasAuthority('can_establishment_module_read')")
	public PageResponse<SchoolModulesResponse> list(@RequestParam(required = false) String search,
		@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "10") int size, Authentication authentication) {
		return PageResponse.of(modules.findAll(search, page, size, authentication.getName()).map(SchoolModulesResponse::from));
	}

	@PutMapping
	@PreAuthorize("hasAuthority('can_establishment_module_update')")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void update(@Valid @RequestBody UpdateSchoolModulesRequest request, Authentication authentication) {
		modules.update(request.establishmentIds(), request.enabledModules(), request.disabledModules(), authentication.getName());
	}
}
