package com.galactique.gestionecole.campuses.api.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.galactique.gestionecole.campuses.api.dto.CampusResponse;
import com.galactique.gestionecole.campuses.api.dto.CampusSummaryResponse;
import com.galactique.gestionecole.campuses.api.dto.CreateCampusRequest;
import com.galactique.gestionecole.campuses.api.dto.UpdateCampusRequest;
import com.galactique.gestionecole.campuses.application.CampusApplicationService;
import com.galactique.gestionecole.campuses.application.CampusCommand;
import com.galactique.gestionecole.employees.application.EmployeeActor;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/establishments/{establishmentId}/campuses")
public class CampusController {
	private final CampusApplicationService campuses;

	public CampusController(CampusApplicationService campuses) {
		this.campuses = campuses;
	}

	/** Retourne les campus actifs, et les campus archivés sur demande. */
	@GetMapping
	@PreAuthorize("hasAuthority('can_campus_read')")
	public List<CampusResponse> list(@PathVariable UUID establishmentId,
		@RequestParam(defaultValue = "false") boolean includeArchived, Authentication authentication) {
		return campuses.findAll(establishmentId, includeArchived, actor(authentication)).stream()
			.map(CampusResponse::from).toList();
	}

	/** Retourne les salles, places et inscrits par campus pour une année scolaire. */
	@GetMapping("/summary")
	@PreAuthorize("hasAuthority('can_campus_read')")
	public List<CampusSummaryResponse> summary(@PathVariable UUID establishmentId, @RequestParam UUID academicYearId,
		Authentication authentication) {
		return campuses.summarize(establishmentId, academicYearId, actor(authentication)).stream()
			.map(CampusSummaryResponse::from).toList();
	}

	/** Crée un campus. */
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('can_campus_create')")
	public CampusResponse create(@PathVariable UUID establishmentId, @Valid @RequestBody CreateCampusRequest request,
		Authentication authentication) {
		return CampusResponse.from(campuses.create(establishmentId, new CampusCommand(request.code(), request.name(),
			request.address(), request.city(), request.phone()), actor(authentication)));
	}

	/** Modifie partiellement un campus actif. */
	@PatchMapping("/{campusId}")
	@PreAuthorize("hasAuthority('can_campus_update')")
	public CampusResponse update(@PathVariable UUID establishmentId, @PathVariable UUID campusId,
		@Valid @RequestBody UpdateCampusRequest request, Authentication authentication) {
		return CampusResponse.from(campuses.update(establishmentId, campusId, new CampusCommand(request.code(),
			request.name(), request.address(), request.city(), request.phone()), actor(authentication)));
	}

	/** Archive un campus sans salle dans une année ouverte. */
	@DeleteMapping("/{campusId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("hasAuthority('can_campus_delete')")
	public void archive(@PathVariable UUID establishmentId, @PathVariable UUID campusId, Authentication authentication) {
		campuses.archive(establishmentId, campusId, actor(authentication));
	}

	private static EmployeeActor actor(Authentication authentication) {
		return new EmployeeActor(authentication.getName());
	}
}
