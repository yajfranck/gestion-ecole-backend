package com.galactique.gestionecole.schoolclasses.api.controller;

import java.util.List;
import java.util.Map;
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

import com.galactique.gestionecole.shared.api.dto.PageResponse;
import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.schoolclasses.api.dto.CreateSchoolClassRequest;
import com.galactique.gestionecole.schoolclasses.api.dto.CreateSchoolClassesRequest;
import com.galactique.gestionecole.schoolclasses.api.dto.SchoolClassResponse;
import com.galactique.gestionecole.schoolclasses.api.dto.UpdateSchoolClassRequest;
import com.galactique.gestionecole.schoolclasses.application.CreateSchoolClassCommand;
import com.galactique.gestionecole.schoolclasses.application.SchoolCatalogApplicationService;
import com.galactique.gestionecole.schoolclasses.application.UpdateSchoolClassCommand;
import com.galactique.gestionecole.schoolclasses.domain.ClassroomStatistics;

import jakarta.validation.Valid;

/**
 * Une classe est un niveau permanent de l’établissement (« Sixième ») : elle ne dépend plus de
 * l’année scolaire. Les effectifs et capacités restent annuels et ne sont donc renseignés que
 * lorsqu’une année est précisée par {@code academicYearId}.
 */
@RestController
@RequestMapping("/api/v1/establishments/{establishmentId}/classes")
public class SchoolClassController {
	private final SchoolCatalogApplicationService schoolCatalogApplicationService;

	public SchoolClassController(SchoolCatalogApplicationService schoolCatalogApplicationService) {
		this.schoolCatalogApplicationService = schoolCatalogApplicationService;
	}

	/** Retourne les classes actives de l’établissement. */
	@GetMapping
	@PreAuthorize("hasAuthority('can_school_class_read')")
	public List<SchoolClassResponse> getClasses(@PathVariable UUID establishmentId,
		@RequestParam(required = false) UUID academicYearId, Authentication authentication) {
		var actor = toActor(authentication);
		var statistics = statistics(establishmentId, academicYearId, actor);
		return schoolCatalogApplicationService.findClasses(establishmentId, actor)
			.stream().map(schoolClass -> SchoolClassResponse.from(schoolClass,
				statistics.getOrDefault(schoolClass.id(), ClassroomStatistics.empty()))).toList();
	}

	/** Recherche paginée par nom, code ou série ; {@code series} limite à une série exacte. */
	@GetMapping("/search")
	@PreAuthorize("hasAuthority('can_school_class_read')")
	public PageResponse<SchoolClassResponse> searchClasses(@PathVariable UUID establishmentId,
		@RequestParam(required = false) UUID academicYearId, @RequestParam(required = false) String search,
		@RequestParam(required = false) String series, @RequestParam(defaultValue = "0") int page,
		@RequestParam(defaultValue = "10") int size, Authentication authentication) {
		var actor = toActor(authentication);
		var statistics = statistics(establishmentId, academicYearId, actor);
		return PageResponse.of(schoolCatalogApplicationService.searchClasses(establishmentId, search, series, page, size, actor)
			.map(schoolClass -> SchoolClassResponse.from(schoolClass,
				statistics.getOrDefault(schoolClass.id(), ClassroomStatistics.empty()))));
	}

	/** Séries proposées comme filtre de recherche. */
	@GetMapping("/series")
	@PreAuthorize("hasAuthority('can_school_class_read')")
	public List<String> getSeries(@PathVariable UUID establishmentId, Authentication authentication) {
		return schoolCatalogApplicationService.findClassSeries(establishmentId, toActor(authentication));
	}

	/** Retourne une classe identifiée de l’établissement. */
	@GetMapping("/{schoolClassId}")
	@PreAuthorize("hasAuthority('can_school_class_read')")
	public SchoolClassResponse getClass(@PathVariable UUID establishmentId, @PathVariable UUID schoolClassId,
		@RequestParam(required = false) UUID academicYearId, Authentication authentication) {
		var actor = toActor(authentication);
		var schoolClass = schoolCatalogApplicationService.findClass(establishmentId, schoolClassId, actor);
		return SchoolClassResponse.from(schoolClass, statistics(establishmentId, academicYearId, actor)
			.getOrDefault(schoolClass.id(), ClassroomStatistics.empty()));
	}

	/** Crée une classe dans l’établissement. */
	@PostMapping
	@PreAuthorize("hasAuthority('can_school_class_create') and @callerScopeService.hasEstablishmentAccess(authentication.name, #establishmentId)")
	@ResponseStatus(HttpStatus.CREATED)
	public SchoolClassResponse createClass(@PathVariable UUID establishmentId,
		@Valid @RequestBody CreateSchoolClassRequest request, Authentication authentication) {
		return SchoolClassResponse.from(schoolCatalogApplicationService.createClass(establishmentId,
			new CreateSchoolClassCommand(request.code(), request.name(), request.series()),
			toActor(authentication)));
	}

	/** Crée atomiquement plusieurs classes sans créer leurs salles. */
	@PostMapping("/bulk")
	@PreAuthorize("hasAuthority('can_school_class_create') and @callerScopeService.hasEstablishmentAccess(authentication.name, #establishmentId)")
	@ResponseStatus(HttpStatus.CREATED)
	public List<SchoolClassResponse> createClasses(@PathVariable UUID establishmentId,
		@RequestBody CreateSchoolClassesRequest request, Authentication authentication) {
		List<CreateSchoolClassCommand> commands = null;
		if (request != null && request.classes() != null) {
			commands = new java.util.ArrayList<>(request.classes().size());
			for (var item : request.classes()) {
				if (item == null) {
					commands.add(null);
				} else {
					commands.add(new CreateSchoolClassCommand(item.code(), item.name(), item.series()));
				}
			}
		}
		return schoolCatalogApplicationService.createClasses(establishmentId, commands,
			toActor(authentication)).stream().map(SchoolClassResponse::from).toList();
	}

	/** Modifie le code, le nom ou la série facultative d’une classe. */
	@PatchMapping("/{schoolClassId}")
	@PreAuthorize("hasAuthority('can_school_class_update')")
	public SchoolClassResponse updateClass(@PathVariable UUID establishmentId, @PathVariable UUID schoolClassId,
		@Valid @RequestBody UpdateSchoolClassRequest request, Authentication authentication) {
		return SchoolClassResponse.from(schoolCatalogApplicationService.updateClass(establishmentId, schoolClassId,
			new UpdateSchoolClassCommand(request.code(), request.name(), request.series()),
			toActor(authentication)));
	}

	/** Archive une classe sans supprimer ses données historiques. */
	@DeleteMapping("/{schoolClassId}")
	@PreAuthorize("hasAuthority('can_school_class_delete')")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void archiveClass(@PathVariable UUID establishmentId, @PathVariable UUID schoolClassId,
		Authentication authentication) {
		schoolCatalogApplicationService.archiveClass(establishmentId, schoolClassId, toActor(authentication));
	}

	private Map<UUID, ClassroomStatistics> statistics(UUID establishmentId, UUID academicYearId, EmployeeActor actor) {
		return academicYearId == null ? Map.of()
			: schoolCatalogApplicationService.findClassroomStatistics(establishmentId, academicYearId, actor);
	}

	private EmployeeActor toActor(Authentication authentication) {
		return new EmployeeActor(authentication.getName());
	}
}
