package com.galactique.gestionecole.certificates.api.controller;

import java.nio.charset.StandardCharsets;
import java.util.List;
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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.galactique.gestionecole.certificates.api.dto.CertificateAvailabilityResponse;
import com.galactique.gestionecole.certificates.api.dto.EnrollmentCertificateDeliveryResponse;
import com.galactique.gestionecole.certificates.api.dto.SendEnrollmentCertificateRequest;
import com.galactique.gestionecole.certificates.application.EnrollmentCertificateService;
import com.galactique.gestionecole.employees.application.EmployeeActor;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/students/{studentId}/enrollment-certificate")
public class EnrollmentCertificateController {
	private final EnrollmentCertificateService certificates;

	public EnrollmentCertificateController(EnrollmentCertificateService certificates) {
		this.certificates = certificates;
	}

	/** Indique si le certificat peut être délivré et, sinon, ce qui manque. */
	@GetMapping
	@PreAuthorize("hasAuthority('can_enrollment_certificate_read') or hasAuthority('can_enrollment_certificate_send')")
	public CertificateAvailabilityResponse availability(@PathVariable UUID establishmentId,
		@PathVariable UUID academicYearId, @PathVariable UUID studentId, Authentication authentication) {
		return CertificateAvailabilityResponse.from(certificates.availability(establishmentId, academicYearId,
			studentId, toActor(authentication)));
	}

	/** Génère le certificat de scolarité de l’élève pour l’année indiquée. */
	@GetMapping(value = "/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
	@PreAuthorize("hasAuthority('can_enrollment_certificate_read')")
	public ResponseEntity<byte[]> download(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId,
		@PathVariable UUID studentId, Authentication authentication) {
		var pdf = certificates.generate(establishmentId, academicYearId, studentId, toActor(authentication));
		return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).cacheControl(CacheControl.noStore())
			.header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
				.filename(pdf.fileName(), StandardCharsets.UTF_8).build().toString())
			.contentLength(pdf.content().length).body(pdf.content());
	}

	/** Envoie le certificat par e-mail aux tuteurs liés à l’élève. */
	@PostMapping("/email")
	@PreAuthorize("hasAuthority('can_enrollment_certificate_send')")
	public EnrollmentCertificateDeliveryResponse send(@PathVariable UUID establishmentId,
		@PathVariable UUID academicYearId, @PathVariable UUID studentId,
		@Valid @RequestBody(required = false) SendEnrollmentCertificateRequest request, Authentication authentication) {
		List<UUID> guardianIds = request == null || request.guardianIds() == null ? List.of() : request.guardianIds();
		return EnrollmentCertificateDeliveryResponse.from(certificates.send(establishmentId, academicYearId, studentId,
			guardianIds, toActor(authentication)));
	}

	private EmployeeActor toActor(Authentication authentication) {
		return new EmployeeActor(authentication.getName());
	}
}
