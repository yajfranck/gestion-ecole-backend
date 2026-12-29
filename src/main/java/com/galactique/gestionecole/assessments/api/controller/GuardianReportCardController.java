package com.galactique.gestionecole.assessments.api.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.galactique.gestionecole.assessments.api.dto.GradeDtos.GuardianReportCardResponse;
import com.galactique.gestionecole.assessments.application.ReportCardService;
import com.galactique.gestionecole.guardians.application.GuardianChildPortalApplicationService;

/** Bulletins publiés de l'enfant ; les notes non publiées ne sont jamais exposées ici. */
@RestController
@RequestMapping("/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/report-cards")
public class GuardianReportCardController {
	private final ReportCardService reportCards;
	private final GuardianChildPortalApplicationService portal;

	public GuardianReportCardController(ReportCardService reportCards, GuardianChildPortalApplicationService portal) {
		this.reportCards = reportCards;
		this.portal = portal;
	}

	@GetMapping
	@PreAuthorize("hasAuthority('can_guardian_read_children')")
	public List<GuardianReportCardResponse> getChildReportCards(@PathVariable UUID establishmentId, @PathVariable UUID studentId,
		@PathVariable UUID academicYearId, Authentication authentication) {
		portal.requireEnrollment(authentication.getName(), establishmentId, studentId, academicYearId);
		return reportCards.findForGuardian(establishmentId, academicYearId, studentId).stream().map(GuardianReportCardResponse::from).toList();
	}

	@GetMapping(value = "/{reportCardId}/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
	@PreAuthorize("hasAuthority('can_guardian_read_children')")
	public ResponseEntity<byte[]> downloadChildReportCard(@PathVariable UUID establishmentId, @PathVariable UUID studentId,
		@PathVariable UUID academicYearId, @PathVariable UUID reportCardId, Authentication authentication) {
		portal.requireEnrollment(authentication.getName(), establishmentId, studentId, academicYearId);
		return ReportCardDownloads.response(reportCards.printForGuardian(establishmentId, academicYearId, studentId, reportCardId));
	}
}
