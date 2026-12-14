package com.galactique.gestionecole.enrollments.api.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.enrollments.api.dto.AssignClassroomStudentsRequest;
import com.galactique.gestionecole.enrollments.api.dto.ClassroomAssignmentCandidateResponse;
import com.galactique.gestionecole.enrollments.api.dto.ClassroomAssignmentResponse;
import com.galactique.gestionecole.enrollments.application.ClassroomAssignmentApplicationService;
import com.galactique.gestionecole.enrollments.application.ClassroomAssignmentValidationException;
import com.galactique.gestionecole.shared.api.dto.PageResponse;

import jakarta.validation.Valid;

/** Rattachement à une salle d'élèves déjà inscrits dans sa classe. */
@RestController
@RequestMapping("/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}")
public class ClassroomAssignmentController {
	private static final String TUITION_READ = "can_tuition_read";
	private final ClassroomAssignmentApplicationService service;

	public ClassroomAssignmentController(ClassroomAssignmentApplicationService service) {
		this.service = service;
	}

	@GetMapping("/classroom-assignment-candidates")
	@PreAuthorize("hasAuthority('can_enrollment_read')")
	public PageResponse<ClassroomAssignmentCandidateResponse> getCandidates(@PathVariable UUID establishmentId,
		@PathVariable UUID academicYearId, @PathVariable UUID schoolClassId,
		@RequestParam(required = false) String search,
		@RequestParam(defaultValue = "false") boolean withoutClassroomOnly,
		@RequestParam(name = "studentId", required = false) List<UUID> studentIds,
		@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
		Authentication authentication) {
		if (studentIds != null && (studentIds.size() > ClassroomAssignmentApplicationService.MAX_BATCH_SIZE
			|| studentIds.contains(null))) {
			throw new ClassroomAssignmentValidationException("studentId accepts 1 to 100 identifiers");
		}
		boolean financial = hasAuthority(authentication, TUITION_READ);
		var result = service.findCandidates(establishmentId, academicYearId, schoolClassId, search,
			withoutClassroomOnly, studentIds, page, size, actor(authentication));
		return PageResponse.of(result.content().stream()
			.map(candidate -> ClassroomAssignmentCandidateResponse.from(candidate, financial)).toList(),
			result.page(), result.size(), result.totalElements());
	}

	@PutMapping("/classrooms/{classroomId}/students")
	@PreAuthorize("hasAuthority('can_enrollment_update')")
	public ClassroomAssignmentResponse assign(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId,
		@PathVariable UUID schoolClassId, @PathVariable UUID classroomId,
		@Valid @RequestBody AssignClassroomStudentsRequest request, Authentication authentication) {
		return ClassroomAssignmentResponse.from(service.assign(establishmentId, academicYearId, schoolClassId,
			classroomId, request.studentIds(), hasAuthority(authentication, TUITION_READ), actor(authentication)));
	}

	private static boolean hasAuthority(Authentication authentication, String authority) {
		return authentication.getAuthorities().stream().anyMatch(granted -> authority.equals(granted.getAuthority()));
	}

	private static EmployeeActor actor(Authentication authentication) {
		return new EmployeeActor(authentication.getName());
	}
}
