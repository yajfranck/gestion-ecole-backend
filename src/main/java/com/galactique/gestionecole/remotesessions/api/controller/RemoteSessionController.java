package com.galactique.gestionecole.remotesessions.api.controller;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.galactique.gestionecole.remotesessions.api.dto.CreateRemoteSessionRequest;
import com.galactique.gestionecole.remotesessions.api.dto.RecordParticipationRequest;
import com.galactique.gestionecole.remotesessions.api.dto.RemoteSessionResponse;
import com.galactique.gestionecole.remotesessions.api.dto.StudentParticipationResponse;
import com.galactique.gestionecole.remotesessions.api.dto.UpdateRemoteSessionRequest;
import com.galactique.gestionecole.remotesessions.application.RemoteSessionApplicationService;
import com.galactique.gestionecole.remotesessions.domain.RemoteSession;
import com.galactique.gestionecole.shared.api.dto.PageResponse;

@RestController
@RequestMapping("/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/remote-sessions")
public class RemoteSessionController {
	private final RemoteSessionApplicationService sessions;
	private final Clock clock;

	public RemoteSessionController(RemoteSessionApplicationService sessions, Clock clock) {
		this.sessions = sessions;
		this.clock = clock;
	}

	@GetMapping
	@PreAuthorize("hasAuthority('can_remote_session_read')")
	public PageResponse<RemoteSessionResponse> list(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId,
		@RequestParam(required = false) UUID schoolClassId,
		@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
		@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
		@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size, Authentication authentication) {
		var result = sessions.findPage(establishmentId, academicYearId, schoolClassId, from, to, page, size,
			authentication.getName());
		return PageResponse.of(result.content().stream().map(this::response).toList(), page, size, result.totalElements());
	}

	@PostMapping
	@PreAuthorize("hasAuthority('can_remote_session_create')")
	@ResponseStatus(HttpStatus.CREATED)
	public RemoteSessionResponse create(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId,
		@RequestBody CreateRemoteSessionRequest request, Authentication authentication) {
		return response(sessions.create(establishmentId, academicYearId, request.toCommand(), authentication.getName()));
	}

	@GetMapping("/{sessionId}")
	@PreAuthorize("hasAuthority('can_remote_session_read')")
	public RemoteSessionResponse get(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId,
		@PathVariable UUID sessionId, Authentication authentication) {
		return response(sessions.get(establishmentId, academicYearId, sessionId, authentication.getName()));
	}

	@PatchMapping("/{sessionId}")
	@PreAuthorize("hasAuthority('can_remote_session_update')")
	public RemoteSessionResponse update(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId,
		@PathVariable UUID sessionId, @RequestBody UpdateRemoteSessionRequest request, Authentication authentication) {
		return response(sessions.update(establishmentId, academicYearId, sessionId, request.toCommand(), authentication.getName()));
	}

	@PostMapping("/{sessionId}/cancel")
	@PreAuthorize("hasAuthority('can_remote_session_cancel')")
	public RemoteSessionResponse cancel(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId,
		@PathVariable UUID sessionId, Authentication authentication) {
		return response(sessions.cancel(establishmentId, academicYearId, sessionId, authentication.getName()));
	}

	@GetMapping("/{sessionId}/participation")
	@PreAuthorize("hasAuthority('can_remote_session_read')")
	public List<StudentParticipationResponse> participation(@PathVariable UUID establishmentId,
		@PathVariable UUID academicYearId, @PathVariable UUID sessionId, Authentication authentication) {
		return sessions.findParticipation(establishmentId, academicYearId, sessionId, authentication.getName()).stream()
			.map(StudentParticipationResponse::from).toList();
	}

	@PutMapping("/{sessionId}/participation")
	@PreAuthorize("hasAuthority('can_remote_session_attendance_write')")
	public List<StudentParticipationResponse> recordParticipation(@PathVariable UUID establishmentId,
		@PathVariable UUID academicYearId, @PathVariable UUID sessionId, @RequestBody RecordParticipationRequest request,
		Authentication authentication) {
		return sessions.recordParticipation(establishmentId, academicYearId, sessionId, request.toDomain(),
			authentication.getName()).stream().map(StudentParticipationResponse::from).toList();
	}

	private RemoteSessionResponse response(RemoteSession session) {
		return RemoteSessionResponse.from(session, clock.instant());
	}
}
