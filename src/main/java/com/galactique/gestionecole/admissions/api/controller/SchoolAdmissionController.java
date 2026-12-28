package com.galactique.gestionecole.admissions.api.controller;

import java.util.UUID;

import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.galactique.gestionecole.admissions.api.dto.AcceptAdmissionRequest;
import com.galactique.gestionecole.admissions.api.dto.AdmissionDetailResponse;
import com.galactique.gestionecole.admissions.api.dto.AdmissionMessageRequest;
import com.galactique.gestionecole.admissions.api.dto.AdmissionResponse;
import com.galactique.gestionecole.admissions.api.dto.AdmissionSettingsDto;
import com.galactique.gestionecole.admissions.api.dto.PendingAdmissionResponse;
import com.galactique.gestionecole.admissions.application.SchoolAdmissionService;
import com.galactique.gestionecole.admissions.domain.AdmissionStatus;
import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.shared.api.dto.PageResponse;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/establishments/{establishmentId}")
public class SchoolAdmissionController {
	private final SchoolAdmissionService admissions;

	public SchoolAdmissionController(SchoolAdmissionService admissions) {
		this.admissions = admissions;
	}

	@GetMapping("/admission-settings")
	@PreAuthorize("hasAuthority('can_admission_read')")
	public AdmissionSettingsDto settings(@PathVariable UUID establishmentId, Authentication authentication) {
		return AdmissionSettingsDto.from(admissions.findSettings(establishmentId, actor(authentication)));
	}

	@PutMapping("/admission-settings")
	@PreAuthorize("hasAuthority('can_admission_settings_update')")
	public AdmissionSettingsDto updateSettings(@PathVariable UUID establishmentId, @Valid @RequestBody AdmissionSettingsDto request,
		Authentication authentication) {
		return AdmissionSettingsDto.from(admissions.updateSettings(establishmentId, request.toSettings(), actor(authentication)));
	}

	@GetMapping("/admissions")
	@PreAuthorize("hasAuthority('can_admission_read')")
	public PageResponse<AdmissionResponse> list(@PathVariable UUID establishmentId, @RequestParam(required = false) AdmissionStatus status,
		@RequestParam(required = false) String search, @RequestParam(defaultValue = "0") int page,
		@RequestParam(defaultValue = "10") int size, Authentication authentication) {
		return PageResponse.of(admissions.findAll(establishmentId, status, search, page, size, actor(authentication)).map(AdmissionResponse::from));
	}

	@GetMapping("/admissions/{requestId}")
	@PreAuthorize("hasAuthority('can_admission_read')")
	public AdmissionDetailResponse find(@PathVariable UUID establishmentId, @PathVariable UUID requestId, Authentication authentication) {
		return AdmissionDetailResponse.from(admissions.find(establishmentId, requestId, actor(authentication)));
	}

	@GetMapping("/admissions/{requestId}/documents/{documentId}")
	@PreAuthorize("hasAuthority('can_admission_read')")
	public ResponseEntity<InputStreamResource> download(@PathVariable UUID establishmentId, @PathVariable UUID requestId,
		@PathVariable UUID documentId, Authentication authentication) {
		return AdmissionDownloads.response(admissions.download(establishmentId, requestId, documentId, actor(authentication)));
	}

	@PostMapping("/admissions/{requestId}/request-changes")
	@PreAuthorize("hasAuthority('can_admission_review')")
	public AdmissionDetailResponse requestChanges(@PathVariable UUID establishmentId, @PathVariable UUID requestId,
		@Valid @RequestBody AdmissionMessageRequest request, Authentication authentication) {
		return AdmissionDetailResponse.from(admissions.requestChanges(establishmentId, requestId, request.message(), actor(authentication)));
	}

	@PostMapping("/admissions/{requestId}/reject")
	@PreAuthorize("hasAuthority('can_admission_review')")
	public AdmissionDetailResponse reject(@PathVariable UUID establishmentId, @PathVariable UUID requestId,
		@Valid @RequestBody AdmissionMessageRequest request, Authentication authentication) {
		return AdmissionDetailResponse.from(admissions.reject(establishmentId, requestId, request.message(), actor(authentication)));
	}

	@PostMapping("/admissions/{requestId}/accept")
	@PreAuthorize("hasAuthority('can_admission_review') and hasAuthority('can_student_create')")
	public AdmissionDetailResponse accept(@PathVariable UUID establishmentId, @PathVariable UUID requestId,
		@Valid @RequestBody AcceptAdmissionRequest request, Authentication authentication) {
		return AdmissionDetailResponse.from(admissions.accept(establishmentId, requestId, request.paymentRequired(), actor(authentication)));
	}

	@PostMapping("/admissions/{requestId}/invitation")
	@PreAuthorize("hasAuthority('can_admission_review')")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void sendInvitation(@PathVariable UUID establishmentId, @PathVariable UUID requestId,
		@RequestParam(defaultValue = "true") boolean paymentRequired, Authentication authentication) {
		admissions.sendInvitation(establishmentId, requestId, paymentRequired, actor(authentication));
	}

	/** Indique si le parent de cet élève sera invité après le règlement du premier frais. */
	@GetMapping("/students/{studentId}/pending-admission")
	@PreAuthorize("hasAuthority('can_guardian_read')")
	public PendingAdmissionResponse pendingAdmission(@PathVariable UUID establishmentId, @PathVariable UUID studentId,
		Authentication authentication) {
		return admissions.findAwaitingPayment(establishmentId, studentId, actor(authentication))
			.map(item -> new PendingAdmissionResponse(true, item.guardianFirstName() + " " + item.guardianLastName()))
			.orElseGet(() -> new PendingAdmissionResponse(false, null));
	}

	private static EmployeeActor actor(Authentication authentication) {
		return new EmployeeActor(authentication.getName());
	}
}
