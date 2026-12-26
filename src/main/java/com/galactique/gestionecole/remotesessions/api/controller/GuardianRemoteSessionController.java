package com.galactique.gestionecole.remotesessions.api.controller;

import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.galactique.gestionecole.remotesessions.api.dto.ChildRemoteSessionResponse;
import com.galactique.gestionecole.remotesessions.api.dto.RemoteSessionResponse;
import com.galactique.gestionecole.remotesessions.application.RemoteSessionApplicationService;
import com.galactique.gestionecole.shared.api.dto.PageResponse;

@RestController
public class GuardianRemoteSessionController {
	private final RemoteSessionApplicationService sessions;
	private final Clock clock;

	public GuardianRemoteSessionController(RemoteSessionApplicationService sessions, Clock clock) {
		this.sessions = sessions;
		this.clock = clock;
	}

	@GetMapping("/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/remote-sessions")
	@PreAuthorize("hasAuthority('can_guardian_read_children')")
	public PageResponse<ChildRemoteSessionResponse> list(@PathVariable UUID establishmentId, @PathVariable UUID studentId,
		@PathVariable UUID academicYearId,
		@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
		@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
		@RequestParam(defaultValue = "0") int page,
		@RequestParam(defaultValue = "20") int size, Authentication authentication) {
		var result = sessions.findForGuardian(establishmentId, studentId, academicYearId, from, to, page, size,
			authentication.getName());
		var now = clock.instant();
		return PageResponse.of(result.content().stream().map(item -> new ChildRemoteSessionResponse(
			RemoteSessionResponse.from(item.session(), now), item.participation())).toList(), page, size, result.totalElements());
	}
}
