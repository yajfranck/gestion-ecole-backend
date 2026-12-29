package com.galactique.gestionecole.assessments.api.controller;

import java.util.List;
import java.util.UUID;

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

import com.galactique.gestionecole.assessments.api.dto.GradeDtos.AssessmentRequest;
import com.galactique.gestionecole.assessments.api.dto.GradeDtos.AssessmentResponse;
import com.galactique.gestionecole.assessments.api.dto.GradeDtos.ClassResultsResponse;
import com.galactique.gestionecole.assessments.api.dto.GradeDtos.SaveCoefficientsRequest;
import com.galactique.gestionecole.assessments.api.dto.GradeDtos.SaveCouncilRequest;
import com.galactique.gestionecole.assessments.api.dto.GradeDtos.SaveScoresRequest;
import com.galactique.gestionecole.assessments.api.dto.GradeDtos.SaveSettingsRequest;
import com.galactique.gestionecole.assessments.api.dto.GradeDtos.ScoreSheetResponse;
import com.galactique.gestionecole.assessments.api.dto.GradeDtos.SettingsResponse;
import com.galactique.gestionecole.assessments.api.dto.GradeDtos.SubjectCoefficientDto;
import com.galactique.gestionecole.assessments.application.AssessmentService;
import com.galactique.gestionecole.assessments.application.GradeActor;
import com.galactique.gestionecole.assessments.application.GradingConfigurationService;
import com.galactique.gestionecole.assessments.application.ReportCardService;

import jakarta.validation.Valid;

/** {@code scopeId} désigne une période du calendrier ou un trimestre des réglages. */
@RestController
@RequestMapping("/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/grades")
public class GradeController {
	private final GradingConfigurationService configuration;
	private final AssessmentService assessments;
	private final ReportCardService reportCards;

	public GradeController(GradingConfigurationService configuration, AssessmentService assessments, ReportCardService reportCards) {
		this.configuration = configuration;
		this.assessments = assessments;
		this.reportCards = reportCards;
	}

	@GetMapping("/settings")
	@PreAuthorize("hasAuthority('can_grade_read')")
	public SettingsResponse getGradingSettings(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId, Authentication authentication) {
		return SettingsResponse.from(configuration.find(establishmentId, academicYearId, actor(authentication)));
	}

	@PutMapping("/settings")
	@PreAuthorize("hasAuthority('can_grade_configure')")
	public SettingsResponse saveGradingSettings(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId,
		@Valid @RequestBody SaveSettingsRequest request, Authentication authentication) {
		return SettingsResponse.from(configuration.save(establishmentId, academicYearId, request.toSettings(), actor(authentication)));
	}

	@GetMapping("/classes/{schoolClassId}/coefficients")
	@PreAuthorize("hasAuthority('can_grade_read')")
	public List<SubjectCoefficientDto> getSubjectCoefficients(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId,
		@PathVariable UUID schoolClassId, Authentication authentication) {
		return configuration.findSubjects(establishmentId, academicYearId, schoolClassId, actor(authentication)).stream()
			.map(SubjectCoefficientDto::from).toList();
	}

	@PutMapping("/classes/{schoolClassId}/coefficients")
	@PreAuthorize("hasAuthority('can_grade_configure')")
	public List<SubjectCoefficientDto> saveSubjectCoefficients(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId,
		@PathVariable UUID schoolClassId, @Valid @RequestBody SaveCoefficientsRequest request, Authentication authentication) {
		return configuration.saveCoefficients(establishmentId, academicYearId, schoolClassId, request.toMap(), actor(authentication)).stream()
			.map(SubjectCoefficientDto::from).toList();
	}

	@GetMapping("/classrooms/{classroomId}/assessments")
	@PreAuthorize("hasAuthority('can_grade_read')")
	public List<AssessmentResponse> getAssessments(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId, @PathVariable UUID classroomId,
		@RequestParam UUID periodId, @RequestParam(required = false) UUID subjectId, Authentication authentication) {
		return assessments.find(establishmentId, academicYearId, classroomId, periodId, subjectId, actor(authentication)).stream()
			.map(AssessmentResponse::from).toList();
	}

	@PostMapping("/classrooms/{classroomId}/assessments")
	@PreAuthorize("hasAuthority('can_grade_write')")
	@ResponseStatus(HttpStatus.CREATED)
	public AssessmentResponse createAssessment(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId, @PathVariable UUID classroomId,
		@Valid @RequestBody AssessmentRequest request, Authentication authentication) {
		return AssessmentResponse.from(assessments.create(establishmentId, academicYearId, classroomId, request.toInput(), actor(authentication)));
	}

	@PutMapping("/assessments/{assessmentId}")
	@PreAuthorize("hasAuthority('can_grade_write')")
	public AssessmentResponse updateAssessment(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId, @PathVariable UUID assessmentId,
		@Valid @RequestBody AssessmentRequest request, Authentication authentication) {
		return AssessmentResponse.from(assessments.update(establishmentId, academicYearId, assessmentId, request.toInput(), actor(authentication)));
	}

	@DeleteMapping("/assessments/{assessmentId}")
	@PreAuthorize("hasAuthority('can_grade_write')")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void deleteAssessment(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId, @PathVariable UUID assessmentId,
		Authentication authentication) {
		assessments.delete(establishmentId, academicYearId, assessmentId, actor(authentication));
	}

	@GetMapping("/assessments/{assessmentId}/scores")
	@PreAuthorize("hasAuthority('can_grade_read')")
	public ScoreSheetResponse getScores(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId, @PathVariable UUID assessmentId,
		Authentication authentication) {
		return ScoreSheetResponse.from(assessments.findScores(establishmentId, academicYearId, assessmentId, actor(authentication)));
	}

	@PutMapping("/assessments/{assessmentId}/scores")
	@PreAuthorize("hasAuthority('can_grade_write')")
	public ScoreSheetResponse saveScores(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId, @PathVariable UUID assessmentId,
		@Valid @RequestBody SaveScoresRequest request, Authentication authentication) {
		return ScoreSheetResponse.from(assessments.saveScores(establishmentId, academicYearId, assessmentId, request.expectedVersion(),
			request.toMap(), actor(authentication)));
	}

	@GetMapping("/classrooms/{classroomId}/results/{scopeId}")
	@PreAuthorize("hasAuthority('can_grade_read')")
	public ClassResultsResponse getClassResults(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId, @PathVariable UUID classroomId,
		@PathVariable UUID scopeId, Authentication authentication) {
		return ClassResultsResponse.from(reportCards.results(establishmentId, academicYearId, classroomId, scopeId, actor(authentication)));
	}

	@PutMapping("/classrooms/{classroomId}/results/{scopeId}/council")
	@PreAuthorize("hasAuthority('can_grade_publish')")
	public ClassResultsResponse saveClassCouncil(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId, @PathVariable UUID classroomId,
		@PathVariable UUID scopeId, @Valid @RequestBody SaveCouncilRequest request, Authentication authentication) {
		return ClassResultsResponse.from(reportCards.saveCouncil(establishmentId, academicYearId, classroomId, scopeId, request.toMap(), actor(authentication)));
	}

	@PostMapping("/classrooms/{classroomId}/results/{scopeId}/publication")
	@PreAuthorize("hasAuthority('can_grade_publish')")
	public ClassResultsResponse publishReportCards(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId, @PathVariable UUID classroomId,
		@PathVariable UUID scopeId, Authentication authentication) {
		return ClassResultsResponse.from(reportCards.publish(establishmentId, academicYearId, classroomId, scopeId, actor(authentication)));
	}

	@DeleteMapping("/classrooms/{classroomId}/results/{scopeId}/publication")
	@PreAuthorize("hasAuthority('can_grade_publish')")
	public ClassResultsResponse withdrawReportCards(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId, @PathVariable UUID classroomId,
		@PathVariable UUID scopeId, Authentication authentication) {
		return ClassResultsResponse.from(reportCards.withdraw(establishmentId, academicYearId, classroomId, scopeId, actor(authentication)));
	}

	@GetMapping(value = "/classrooms/{classroomId}/results/{scopeId}/students/{studentId}/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
	@PreAuthorize("hasAuthority('can_grade_read')")
	public ResponseEntity<byte[]> downloadReportCard(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId, @PathVariable UUID classroomId,
		@PathVariable UUID scopeId, @PathVariable UUID studentId, Authentication authentication) {
		return ReportCardDownloads.response(reportCards.print(establishmentId, academicYearId, classroomId, scopeId, studentId, actor(authentication)));
	}

	private static GradeActor actor(Authentication authentication) {
		return new GradeActor(authentication.getName(), authentication.getAuthorities().stream()
			.anyMatch(item -> "can_grade_publish".equals(item.getAuthority())));
	}
}
