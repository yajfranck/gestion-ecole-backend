package com.galactique.gestionecole.exams.api.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.galactique.gestionecole.exams.api.dto.ExamDtos.GuardianExamResponse;
import com.galactique.gestionecole.exams.application.ExamService;
import com.galactique.gestionecole.guardians.application.GuardianChildPortalApplicationService;

/** Dossiers d'examen officiel de l'enfant, en lecture seule. */
@RestController
public class GuardianExamController {
	private final ExamService exams;
	private final GuardianChildPortalApplicationService portal;

	public GuardianExamController(ExamService exams, GuardianChildPortalApplicationService portal) {
		this.exams = exams;
		this.portal = portal;
	}

	@GetMapping("/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/exams")
	@PreAuthorize("hasAuthority('can_guardian_read_children')")
	public List<GuardianExamResponse> getChildExams(@PathVariable UUID establishmentId, @PathVariable UUID studentId,
		@PathVariable UUID academicYearId, Authentication authentication) {
		portal.requireEnrollment(authentication.getName(), establishmentId, studentId, academicYearId);
		return exams.findForGuardian(establishmentId, academicYearId, studentId).stream().map(GuardianExamResponse::from).toList();
	}
}
