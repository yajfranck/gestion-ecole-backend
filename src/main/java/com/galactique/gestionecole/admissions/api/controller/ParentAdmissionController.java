package com.galactique.gestionecole.admissions.api.controller;

import java.io.IOException;
import java.util.UUID;

import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.galactique.gestionecole.admissions.api.dto.AdmissionDetailResponse;
import com.galactique.gestionecole.admissions.api.dto.AdmissionDetailsRequest;
import com.galactique.gestionecole.admissions.api.dto.AdmissionDocumentResponse;
import com.galactique.gestionecole.admissions.api.dto.AdmissionResponse;
import com.galactique.gestionecole.admissions.api.dto.AdmissionSchoolDetailResponse;
import com.galactique.gestionecole.admissions.api.dto.AdmissionSchoolResponse;
import com.galactique.gestionecole.admissions.api.dto.CreateAdmissionRequest;
import com.galactique.gestionecole.admissions.application.ParentAdmissionService;
import com.galactique.gestionecole.establishments.domain.EstablishmentType;
import com.galactique.gestionecole.shared.api.dto.PageResponse;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/parent")
public class ParentAdmissionController {
	private final ParentAdmissionService admissions;

	public ParentAdmissionController(ParentAdmissionService admissions) {
		this.admissions = admissions;
	}

	@GetMapping("/admission-schools")
	@PreAuthorize("hasAuthority('can_guardian_admission_read')")
	public PageResponse<AdmissionSchoolResponse> schools(@RequestParam(required = false) EstablishmentType type,
		@RequestParam(required = false) String search, @RequestParam(defaultValue = "0") int page,
		@RequestParam(defaultValue = "10") int size) {
		return PageResponse.of(admissions.findSchools(type, search, page, size).map(AdmissionSchoolResponse::from));
	}

	@GetMapping("/admission-schools/{schoolId}")
	@PreAuthorize("hasAuthority('can_guardian_admission_read')")
	public AdmissionSchoolDetailResponse school(@PathVariable UUID schoolId, Authentication authentication) {
		return AdmissionSchoolDetailResponse.from(admissions.findSchool(schoolId, authentication.getName()));
	}

	@GetMapping("/admission-requests")
	@PreAuthorize("hasAuthority('can_guardian_admission_read')")
	public PageResponse<AdmissionResponse> list(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "10") int size,
		Authentication authentication) {
		return PageResponse.of(admissions.findMine(page, size, authentication.getName()).map(AdmissionResponse::from));
	}

	@GetMapping("/admission-requests/{requestId}")
	@PreAuthorize("hasAuthority('can_guardian_admission_read')")
	public AdmissionDetailResponse find(@PathVariable UUID requestId, Authentication authentication) {
		return AdmissionDetailResponse.from(admissions.find(requestId, authentication.getName()));
	}

	@PostMapping("/admission-requests")
	@PreAuthorize("hasAuthority('can_guardian_admission_write')")
	@ResponseStatus(HttpStatus.CREATED)
	public AdmissionDetailResponse create(@Valid @RequestBody CreateAdmissionRequest request, Authentication authentication) {
		return AdmissionDetailResponse.from(admissions.create(request.establishmentId(), request.details().toDetails(), authentication.getName()));
	}

	@PutMapping("/admission-requests/{requestId}")
	@PreAuthorize("hasAuthority('can_guardian_admission_write')")
	public AdmissionDetailResponse update(@PathVariable UUID requestId, @Valid @RequestBody AdmissionDetailsRequest request,
		Authentication authentication) {
		return AdmissionDetailResponse.from(admissions.update(requestId, request.toDetails(), authentication.getName()));
	}

	@PostMapping(path = "/admission-requests/{requestId}/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@PreAuthorize("hasAuthority('can_guardian_admission_write')")
	@ResponseStatus(HttpStatus.CREATED)
	public AdmissionDocumentResponse upload(@PathVariable UUID requestId, @RequestParam UUID documentTypeId,
		@RequestParam("file") MultipartFile file, Authentication authentication) throws IOException {
		return AdmissionDocumentResponse.from(admissions.addDocument(requestId, documentTypeId, file.getBytes(), file.getOriginalFilename(),
			file.getContentType(), authentication.getName()));
	}

	@GetMapping("/admission-requests/{requestId}/documents/{documentId}")
	@PreAuthorize("hasAuthority('can_guardian_admission_read')")
	public ResponseEntity<InputStreamResource> download(@PathVariable UUID requestId, @PathVariable UUID documentId,
		Authentication authentication) {
		return AdmissionDownloads.response(admissions.download(requestId, documentId, authentication.getName()));
	}

	@DeleteMapping("/admission-requests/{requestId}/documents/{documentId}")
	@PreAuthorize("hasAuthority('can_guardian_admission_write')")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void removeDocument(@PathVariable UUID requestId, @PathVariable UUID documentId, Authentication authentication) {
		admissions.removeDocument(requestId, documentId, authentication.getName());
	}

	@PostMapping("/admission-requests/{requestId}/submit")
	@PreAuthorize("hasAuthority('can_guardian_admission_write')")
	public AdmissionDetailResponse submit(@PathVariable UUID requestId, Authentication authentication) {
		return AdmissionDetailResponse.from(admissions.submit(requestId, authentication.getName()));
	}

	@PostMapping("/admission-requests/{requestId}/withdraw")
	@PreAuthorize("hasAuthority('can_guardian_admission_write')")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void withdraw(@PathVariable UUID requestId, Authentication authentication) {
		admissions.withdraw(requestId, authentication.getName());
	}

	@PostMapping("/admission-requests/{requestId}/invitation/accept")
	@PreAuthorize("hasAuthority('can_guardian_admission_write')")
	public AdmissionDetailResponse acceptInvitation(@PathVariable UUID requestId, Authentication authentication) {
		return AdmissionDetailResponse.from(admissions.acceptInvitation(requestId, authentication.getName()));
	}
}
