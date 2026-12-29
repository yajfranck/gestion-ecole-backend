package com.galactique.gestionecole.attendance.api.controller;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.core.io.InputStreamResource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.galactique.gestionecole.attendance.api.dto.GuardianAbsenceJustificationResponse;
import com.galactique.gestionecole.attendance.application.AbsenceJustificationService;
import com.galactique.gestionecole.guardians.application.GuardianChildPortalApplicationService;
import com.galactique.gestionecole.guardians.application.GuardianNotFoundException;

/** Justifications envoyées par le tuteur pour son propre enfant. */
@RestController
@RequestMapping("/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/absence-justifications")
public class GuardianAbsenceJustificationController {
	private final AbsenceJustificationService justifications;
	private final GuardianChildPortalApplicationService portal;

	public GuardianAbsenceJustificationController(AbsenceJustificationService justifications,
		GuardianChildPortalApplicationService portal) {
		this.justifications = justifications;
		this.portal = portal;
	}

	@GetMapping
	@PreAuthorize("hasAuthority('can_guardian_read_children')")
	public List<GuardianAbsenceJustificationResponse> getChildAbsenceJustifications(@PathVariable UUID establishmentId,
		@PathVariable UUID studentId, @PathVariable UUID academicYearId, Authentication authentication) {
		portal.requireEnrollment(authentication.getName(), establishmentId, studentId, academicYearId);
		return justifications.findForGuardian(establishmentId, academicYearId, studentId).stream()
			.map(GuardianAbsenceJustificationResponse::from).toList();
	}

	@PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@PreAuthorize("hasAuthority('can_guardian_absence_write')")
	@ResponseStatus(HttpStatus.CREATED)
	public GuardianAbsenceJustificationResponse submitChildAbsenceJustification(@PathVariable UUID establishmentId,
		@PathVariable UUID studentId, @PathVariable UUID academicYearId,
		@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startsOn,
		@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endsOn, @RequestParam String reason,
		@RequestParam(name = "file", required = false) MultipartFile file, Authentication authentication) throws IOException {
		if (!portal.requireEnrollment(authentication.getName(), establishmentId, studentId, academicYearId).active()) {
			throw new GuardianNotFoundException();
		}
		return GuardianAbsenceJustificationResponse.from(justifications.submitForGuardian(establishmentId, academicYearId, studentId,
			startsOn, endsOn, reason, file == null ? null
				: new AbsenceJustificationService.File(file.getBytes(), file.getOriginalFilename(), file.getContentType()),
			authentication.getName()));
	}

	@GetMapping("/{justificationId}/document")
	@PreAuthorize("hasAuthority('can_guardian_read_children')")
	public ResponseEntity<InputStreamResource> downloadChildAbsenceDocument(@PathVariable UUID establishmentId,
		@PathVariable UUID studentId, @PathVariable UUID academicYearId, @PathVariable UUID justificationId,
		Authentication authentication) {
		portal.requireEnrollment(authentication.getName(), establishmentId, studentId, academicYearId);
		return AbsenceJustificationDownloads.response(justifications.downloadForGuardian(establishmentId, academicYearId, studentId,
			justificationId));
	}

	@DeleteMapping("/{justificationId}")
	@PreAuthorize("hasAuthority('can_guardian_absence_write')")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void withdrawChildAbsenceJustification(@PathVariable UUID establishmentId, @PathVariable UUID studentId,
		@PathVariable UUID academicYearId, @PathVariable UUID justificationId, Authentication authentication) {
		portal.requireEnrollment(authentication.getName(), establishmentId, studentId, academicYearId);
		justifications.withdrawForGuardian(establishmentId, academicYearId, studentId, justificationId);
	}
}
