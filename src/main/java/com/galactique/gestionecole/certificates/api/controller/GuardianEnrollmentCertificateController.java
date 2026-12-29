package com.galactique.gestionecole.certificates.api.controller;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.galactique.gestionecole.certificates.api.dto.CertificateAvailabilityResponse;
import com.galactique.gestionecole.certificates.application.EnrollmentCertificateService;

/** Certificat de scolarité demandé par le tuteur pour son propre enfant. */
@RestController
@RequestMapping("/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/enrollment-certificate")
public class GuardianEnrollmentCertificateController {
	private final EnrollmentCertificateService certificates;

	public GuardianEnrollmentCertificateController(EnrollmentCertificateService certificates) {
		this.certificates = certificates;
	}

	@GetMapping
	@PreAuthorize("hasAuthority('can_guardian_read_children')")
	public CertificateAvailabilityResponse getChildCertificateAvailability(@PathVariable UUID establishmentId,
		@PathVariable UUID studentId, @PathVariable UUID academicYearId, Authentication authentication) {
		return CertificateAvailabilityResponse.from(certificates.availabilityForGuardian(authentication.getName(),
			establishmentId, academicYearId, studentId));
	}

	@GetMapping(value = "/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
	@PreAuthorize("hasAuthority('can_guardian_read_children')")
	public ResponseEntity<byte[]> downloadChildCertificate(@PathVariable UUID establishmentId,
		@PathVariable UUID studentId, @PathVariable UUID academicYearId, Authentication authentication) {
		var pdf = certificates.generateForGuardian(authentication.getName(), establishmentId, academicYearId, studentId);
		return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).cacheControl(CacheControl.noStore())
			.header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
				.filename(pdf.fileName(), StandardCharsets.UTF_8).build().toString())
			.contentLength(pdf.content().length).body(pdf.content());
	}
}
