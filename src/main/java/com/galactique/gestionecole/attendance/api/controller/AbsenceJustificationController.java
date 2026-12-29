package com.galactique.gestionecole.attendance.api.controller;

import java.util.UUID;

import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.galactique.gestionecole.attendance.api.dto.AbsenceJustificationResponse;
import com.galactique.gestionecole.attendance.api.dto.ReviewAbsenceJustificationRequest;
import com.galactique.gestionecole.attendance.application.AbsenceJustificationService;
import com.galactique.gestionecole.attendance.domain.AbsenceJustificationStatus;
import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.shared.api.dto.PageResponse;
import jakarta.validation.Valid;

/** Un justificatif peut être médical : seuls les employés qui font l'appel le consultent. */
@RestController
@RequestMapping("/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/absence-justifications")
public class AbsenceJustificationController {
	private final AbsenceJustificationService justifications;

	public AbsenceJustificationController(AbsenceJustificationService justifications) {
		this.justifications = justifications;
	}

	@GetMapping
	@PreAuthorize("hasAuthority('can_attendance_write')")
	public PageResponse<AbsenceJustificationResponse> searchAbsenceJustifications(@PathVariable UUID establishmentId,
		@PathVariable UUID academicYearId, @RequestParam(required = false) AbsenceJustificationStatus status,
		@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "10") int size, Authentication authentication) {
		return PageResponse.of(justifications.search(establishmentId, academicYearId, status, page, size,
			actor(authentication, establishmentId)).map(AbsenceJustificationResponse::from));
	}

	@GetMapping("/{justificationId}/document")
	@PreAuthorize("hasAuthority('can_attendance_write')")
	public ResponseEntity<InputStreamResource> downloadAbsenceDocument(@PathVariable UUID establishmentId,
		@PathVariable UUID academicYearId, @PathVariable UUID justificationId, Authentication authentication) {
		return AbsenceJustificationDownloads.response(justifications.download(establishmentId, academicYearId, justificationId,
			actor(authentication, establishmentId)));
	}

	@PostMapping("/{justificationId}/review")
	@PreAuthorize("hasAuthority('can_attendance_write')")
	public AbsenceJustificationResponse reviewAbsenceJustification(@PathVariable UUID establishmentId,
		@PathVariable UUID academicYearId, @PathVariable UUID justificationId,
		@Valid @RequestBody ReviewAbsenceJustificationRequest request, Authentication authentication) {
		return AbsenceJustificationResponse.from(justifications.review(establishmentId, academicYearId, justificationId,
			request.accepted(), request.comment(), actor(authentication, establishmentId)));
	}

	private static EmployeeActor actor(Authentication authentication, UUID establishmentId) {
		return EmployeeActor.scopedStaff(authentication.getName(), establishmentId);
	}
}
