package com.galactique.gestionecole.communication.api.controller;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.galactique.gestionecole.communication.api.dto.AnnouncementRequest;
import com.galactique.gestionecole.communication.api.dto.AnnouncementResponse;
import com.galactique.gestionecole.communication.api.dto.CommunicationPages;
import com.galactique.gestionecole.communication.application.AnnouncementApplicationService;
import com.galactique.gestionecole.communication.domain.AnnouncementStatus;
import com.galactique.gestionecole.shared.api.dto.PageResponse;

@RestController
@RequestMapping("/api/v1/establishments/{establishmentId}/announcements")
public class AnnouncementController {
	private final AnnouncementApplicationService announcements;

	public AnnouncementController(AnnouncementApplicationService announcements) {
		this.announcements = announcements;
	}

	@GetMapping
	@PreAuthorize("hasAuthority('can_announcement_read')")
	public PageResponse<AnnouncementResponse> list(@PathVariable UUID establishmentId,
		@RequestParam(required = false) AnnouncementStatus status, @RequestParam(defaultValue = "0") int page,
		@RequestParam(defaultValue = "20") int size, Authentication authentication) {
		return CommunicationPages.of(announcements.findPage(establishmentId, status, page, size, authentication.getName()),
			AnnouncementResponse::from);
	}

	@PostMapping
	@PreAuthorize("hasAuthority('can_announcement_create')")
	@ResponseStatus(HttpStatus.CREATED)
	public AnnouncementResponse create(@PathVariable UUID establishmentId, @RequestBody AnnouncementRequest request,
		Authentication authentication) {
		return AnnouncementResponse.from(announcements.create(establishmentId, request.toCommand(), authentication.getName()));
	}

	@PatchMapping("/{announcementId}")
	@PreAuthorize("hasAuthority('can_announcement_update')")
	public AnnouncementResponse update(@PathVariable UUID establishmentId, @PathVariable UUID announcementId,
		@RequestBody AnnouncementRequest request, Authentication authentication) {
		return AnnouncementResponse.from(announcements.update(establishmentId, announcementId, request.toCommand(),
			authentication.getName()));
	}

	@PostMapping("/{announcementId}/publish")
	@PreAuthorize("hasAuthority('can_announcement_publish')")
	public AnnouncementResponse publish(@PathVariable UUID establishmentId, @PathVariable UUID announcementId,
		Authentication authentication) {
		return AnnouncementResponse.from(announcements.publish(establishmentId, announcementId, authentication.getName()));
	}

	@PostMapping("/{announcementId}/archive")
	@PreAuthorize("hasAuthority('can_announcement_archive')")
	public AnnouncementResponse archive(@PathVariable UUID establishmentId, @PathVariable UUID announcementId,
		Authentication authentication) {
		return AnnouncementResponse.from(announcements.archive(establishmentId, announcementId, authentication.getName()));
	}
}
