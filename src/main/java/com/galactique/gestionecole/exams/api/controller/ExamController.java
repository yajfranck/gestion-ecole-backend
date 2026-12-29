package com.galactique.gestionecole.exams.api.controller;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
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

import com.galactique.gestionecole.exams.api.dto.ExamDtos.CandidateResponse;
import com.galactique.gestionecole.exams.api.dto.ExamDtos.RegisterCandidatesRequest;
import com.galactique.gestionecole.exams.api.dto.ExamDtos.SaveSessionRequest;
import com.galactique.gestionecole.exams.api.dto.ExamDtos.SessionResponse;
import com.galactique.gestionecole.exams.api.dto.ExamDtos.StudentResponse;
import com.galactique.gestionecole.exams.api.dto.ExamDtos.UpdateCandidateRequest;
import com.galactique.gestionecole.exams.application.ExamService;
import com.galactique.gestionecole.exams.application.ExamService.Actor;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/exam-sessions")
public class ExamController {
	private final ExamService exams;

	public ExamController(ExamService exams) { this.exams = exams; }

	@GetMapping
	@PreAuthorize("hasAuthority('can_exam_read')")
	public List<SessionResponse> getExamSessions(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId, Authentication authentication) {
		return exams.findSessions(establishmentId, academicYearId, actor(authentication)).stream().map(SessionResponse::from).toList();
	}

	@PostMapping
	@PreAuthorize("hasAuthority('can_exam_write')")
	@ResponseStatus(HttpStatus.CREATED)
	public SessionResponse createExamSession(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId,
		@Valid @RequestBody SaveSessionRequest request, Authentication authentication) {
		return SessionResponse.from(exams.create(establishmentId, academicYearId, request.toInput(), actor(authentication)));
	}

	@PutMapping("/{sessionId}")
	@PreAuthorize("hasAuthority('can_exam_write')")
	public SessionResponse updateExamSession(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId, @PathVariable UUID sessionId,
		@Valid @RequestBody SaveSessionRequest request, Authentication authentication) {
		return SessionResponse.from(exams.update(establishmentId, academicYearId, sessionId, request.toInput(), actor(authentication)));
	}

	@DeleteMapping("/{sessionId}")
	@PreAuthorize("hasAuthority('can_exam_write')")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void deleteExamSession(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId, @PathVariable UUID sessionId,
		Authentication authentication) {
		exams.delete(establishmentId, academicYearId, sessionId, actor(authentication));
	}

	@GetMapping("/{sessionId}/eligible-students")
	@PreAuthorize("hasAuthority('can_exam_write')")
	public List<StudentResponse> getEligibleStudents(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId, @PathVariable UUID sessionId,
		@RequestParam UUID schoolClassId, Authentication authentication) {
		return exams.findEligible(establishmentId, academicYearId, sessionId, schoolClassId, actor(authentication)).stream().map(StudentResponse::from).toList();
	}

	@GetMapping("/{sessionId}/candidates")
	@PreAuthorize("hasAuthority('can_exam_read')")
	public List<CandidateResponse> getExamCandidates(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId, @PathVariable UUID sessionId,
		Authentication authentication) {
		var actor = actor(authentication);
		return exams.findCandidates(establishmentId, academicYearId, sessionId, actor).stream().map(item -> CandidateResponse.from(item, actor.finance())).toList();
	}

	@PostMapping("/{sessionId}/candidates")
	@PreAuthorize("hasAuthority('can_exam_write')")
	public List<CandidateResponse> registerExamCandidates(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId, @PathVariable UUID sessionId,
		@Valid @RequestBody RegisterCandidatesRequest request, Authentication authentication) {
		var actor = actor(authentication);
		return exams.register(establishmentId, academicYearId, sessionId, request.studentIds(), actor).stream()
			.map(item -> CandidateResponse.from(item, actor.finance())).toList();
	}

	@PutMapping("/{sessionId}/candidates/{candidateId}")
	@PreAuthorize("hasAuthority('can_exam_write')")
	public CandidateResponse updateExamCandidate(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId, @PathVariable UUID sessionId,
		@PathVariable UUID candidateId, @Valid @RequestBody UpdateCandidateRequest request, Authentication authentication) {
		var actor = actor(authentication);
		return CandidateResponse.from(exams.updateCandidate(establishmentId, academicYearId, sessionId, candidateId, request.toDetails(),
			request.receivedDocumentIds(), actor), actor.finance());
	}

	@DeleteMapping("/{sessionId}/candidates/{candidateId}")
	@PreAuthorize("hasAuthority('can_exam_write')")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void removeExamCandidate(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId, @PathVariable UUID sessionId,
		@PathVariable UUID candidateId, Authentication authentication) {
		exams.removeCandidate(establishmentId, academicYearId, sessionId, candidateId, actor(authentication));
	}

	@GetMapping(value = "/{sessionId}/candidates/export", produces = "text/csv")
	@PreAuthorize("hasAuthority('can_exam_read')")
	public ResponseEntity<byte[]> exportExamCandidates(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId, @PathVariable UUID sessionId,
		Authentication authentication) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=exam-candidates.csv")
			.contentType(new MediaType("text", "csv", StandardCharsets.UTF_8)).body(exams.export(establishmentId, academicYearId, sessionId, actor(authentication)));
	}

	private static Actor actor(Authentication authentication) {
		return new Actor(authentication.getName(), authentication.getAuthorities().stream().anyMatch(item -> "can_tuition_read".equals(item.getAuthority())));
	}
}
