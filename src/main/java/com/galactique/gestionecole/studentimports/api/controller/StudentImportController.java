package com.galactique.gestionecole.studentimports.api.controller;

import java.io.IOException;
import java.net.URI;
import java.util.UUID;

import jakarta.validation.constraints.Size;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.studentimports.api.dto.StudentImportResponse;
import com.galactique.gestionecole.studentimports.application.StudentImportService;
import com.galactique.gestionecole.studentimports.domain.StudentImport;

@RestController
@RequestMapping("/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/student-imports")
public class StudentImportController {
	private final StudentImportService studentImportService;

	public StudentImportController(StudentImportService studentImportService) {
		this.studentImportService = studentImportService;
	}

	/** Accepte un fichier CSV d’élèves et l’importe en arrière-plan. */
	@PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@PreAuthorize("hasAuthority('can_student_import') and hasAuthority('can_student_create') and hasAuthority('can_enrollment_create') and hasAuthority('can_guardian_link')"
		+ " and (#deferralApprovalReason == null or hasAuthority('can_payment_schedule_override'))")
	public ResponseEntity<StudentImportResponse> submit(@PathVariable UUID establishmentId,
		@PathVariable UUID academicYearId, @RequestParam("file") MultipartFile file,
		@RequestParam(required = false) @Size(max = 1000) String deferralApprovalReason, Authentication authentication)
		throws IOException {
		StudentImport studentImport = studentImportService.submit(establishmentId, academicYearId, file.getBytes(),
			deferralApprovalReason,
			toActor(authentication));
		URI location = URI.create("/api/v1/establishments/" + establishmentId + "/school-years/" + academicYearId
			+ "/student-imports/" + studentImport.id());
		return ResponseEntity.accepted().location(location).body(StudentImportResponse.from(studentImport));
	}

	/** Retourne l’avancement ou le résultat d’un import. */
	@GetMapping("/{importId}")
	@PreAuthorize("hasAuthority('can_student_import')")
	public StudentImportResponse get(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId,
		@PathVariable UUID importId, Authentication authentication) {
		return StudentImportResponse.from(studentImportService.find(establishmentId, academicYearId, importId,
			toActor(authentication)));
	}

	private EmployeeActor toActor(Authentication authentication) {
		return new EmployeeActor(authentication.getName());
	}
}
