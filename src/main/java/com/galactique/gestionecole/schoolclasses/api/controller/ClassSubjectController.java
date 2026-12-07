package com.galactique.gestionecole.schoolclasses.api.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.schoolclasses.api.dto.AssignClassSubjectRequest;
import com.galactique.gestionecole.schoolclasses.api.dto.SchoolClassSubjectResponse;
import com.galactique.gestionecole.schoolclasses.application.SchoolCatalogApplicationService;
import com.galactique.gestionecole.schoolclasses.domain.ClassroomSubjectTeacher;

import jakarta.validation.Valid;

/**
 * L’affectation d’une matière à une classe reste sous l’année scolaire : elle peut désigner les
 * enseignants par salle, et une salle appartient à une année.
 */
@RestController
@RequestMapping("/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/subjects")
public class ClassSubjectController {
	private final SchoolCatalogApplicationService schoolCatalogApplicationService;

	public ClassSubjectController(SchoolCatalogApplicationService schoolCatalogApplicationService) {
		this.schoolCatalogApplicationService = schoolCatalogApplicationService;
	}

	/** Retourne les matières affectées à une classe. */
	@GetMapping
	@PreAuthorize("hasAuthority('can_class_subject_read')")
	public List<SchoolClassSubjectResponse> getClassSubjects(@PathVariable UUID establishmentId,
		@PathVariable UUID academicYearId, @PathVariable UUID schoolClassId, Authentication authentication) {
		return schoolCatalogApplicationService.findClassSubjects(establishmentId, academicYearId, schoolClassId,
			toActor(authentication)).stream().map(assignment -> SchoolClassSubjectResponse.from(assignment,
				schoolCatalogApplicationService.findSubjectTeachers(assignment))).toList();
	}

	/** Affecte ou réactive une matière pour une classe. */
	@PutMapping("/{subjectId}")
	@PreAuthorize("hasAuthority('can_class_subject_assign')")
	public SchoolClassSubjectResponse assignSubject(@PathVariable UUID establishmentId,
		@PathVariable UUID academicYearId, @PathVariable UUID schoolClassId, @PathVariable UUID subjectId,
		@Valid @RequestBody(required = false) AssignClassSubjectRequest request,
		Authentication authentication) {
		var teachers = request == null || request.classroomTeachers() == null ? null : request.classroomTeachers().stream()
			.map(teacher -> new ClassroomSubjectTeacher(teacher.classroomId(), teacher.employeeId())).toList();
		var assignment = schoolCatalogApplicationService.assignSubject(establishmentId, academicYearId, schoolClassId,
			subjectId, teachers, toActor(authentication));
		return SchoolClassSubjectResponse.from(assignment, schoolCatalogApplicationService.findSubjectTeachers(assignment));
	}

	/** Archive l’affectation d’une matière à une classe. */
	@DeleteMapping("/{subjectId}")
	@PreAuthorize("hasAuthority('can_class_subject_unassign')")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void unassignSubject(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId,
		@PathVariable UUID schoolClassId, @PathVariable UUID subjectId, Authentication authentication) {
		schoolCatalogApplicationService.unassignSubject(establishmentId, academicYearId, schoolClassId,
			subjectId, toActor(authentication));
	}

	private EmployeeActor toActor(Authentication authentication) {
		return new EmployeeActor(authentication.getName());
	}
}
