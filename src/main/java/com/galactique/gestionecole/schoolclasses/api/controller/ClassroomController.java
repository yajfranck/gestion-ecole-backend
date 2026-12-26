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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.schoolclasses.api.dto.ClassroomResponse;
import com.galactique.gestionecole.schoolclasses.api.dto.CreateClassroomRequest;
import com.galactique.gestionecole.schoolclasses.api.dto.UpdateClassroomRequest;
import com.galactique.gestionecole.schoolclasses.application.SchoolCatalogApplicationService;
import com.galactique.gestionecole.schoolclasses.domain.Classroom;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/classrooms")
public class ClassroomController {
	private final SchoolCatalogApplicationService catalog;
	public ClassroomController(SchoolCatalogApplicationService catalog) { this.catalog = catalog; }

	@GetMapping
	@PreAuthorize("hasAuthority('can_school_class_read')")
	public List<ClassroomResponse> list(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId,
		@PathVariable UUID schoolClassId, Authentication authentication) {
		EmployeeActor actor = actor(authentication);
		var campusNames = catalog.findCampusNames(establishmentId);
		var occupied = catalog.findOccupiedSeats(establishmentId, academicYearId, schoolClassId, actor);
		return catalog.findClassrooms(establishmentId, academicYearId, schoolClassId, actor)
			.stream().map(classroom -> ClassroomResponse.from(classroom, occupied.getOrDefault(classroom.id(), 0L), campusNames))
			.toList();
	}

	@GetMapping("/{classroomId}")
	@PreAuthorize("hasAuthority('can_school_class_read')")
	public ClassroomResponse get(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId,
		@PathVariable UUID schoolClassId, @PathVariable UUID classroomId, Authentication authentication) {
		var classroom = catalog.findClassroom(establishmentId, academicYearId, schoolClassId, classroomId,
			actor(authentication));
		return response(classroom, catalog.countOccupiedSeats(classroom));
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('can_school_class_create')")
	public ClassroomResponse create(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId,
		@PathVariable UUID schoolClassId, @Valid @RequestBody CreateClassroomRequest request, Authentication authentication) {
		return response(catalog.createClassroom(establishmentId, academicYearId, schoolClassId,
			request.code(), request.name(), request.maxStudents(), request.campusId(), actor(authentication)), 0);
	}

	@PatchMapping("/{classroomId}")
	@PreAuthorize("hasAuthority('can_school_class_update')")
	public ClassroomResponse update(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId,
		@PathVariable UUID schoolClassId, @PathVariable UUID classroomId,
		@Valid @RequestBody UpdateClassroomRequest request, Authentication authentication) {
		var classroom = catalog.updateClassroom(establishmentId, academicYearId, schoolClassId, classroomId,
			request.code(), request.name(), request.maxStudents(), request.campusId(),
			Boolean.TRUE.equals(request.clearCampus()), actor(authentication));
		return response(classroom, catalog.countOccupiedSeats(classroom));
	}

	@DeleteMapping("/{classroomId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("hasAuthority('can_school_class_delete')")
	public void archive(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId,
		@PathVariable UUID schoolClassId, @PathVariable UUID classroomId, Authentication authentication) {
		catalog.archiveClassroom(establishmentId, academicYearId, schoolClassId, classroomId, actor(authentication));
	}

	private ClassroomResponse response(Classroom classroom, long occupiedSeats) {
		return ClassroomResponse.from(classroom, occupiedSeats,
			classroom.campusId() == null ? Map.of() : catalog.findCampusNames(classroom.establishmentId()));
	}

	private EmployeeActor actor(Authentication authentication) {
		return new EmployeeActor(authentication.getName());
	}
}
