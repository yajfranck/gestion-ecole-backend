package com.galactique.gestionecole.communication.api.controller;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.galactique.gestionecole.communication.api.dto.CommunicationPages;
import com.galactique.gestionecole.communication.api.dto.CommunicationSummaryResponse;
import com.galactique.gestionecole.communication.api.dto.ReceivedAnnouncementResponse;
import com.galactique.gestionecole.communication.application.ReceivedCommunicationService;
import com.galactique.gestionecole.shared.api.dto.PageResponse;

@RestController
@RequestMapping("/api/v1/me")
public class ReceivedCommunicationController {
	private final ReceivedCommunicationService communications;

	public ReceivedCommunicationController(ReceivedCommunicationService communications) {
		this.communications = communications;
	}

	@GetMapping("/announcements")
	@PreAuthorize("hasAuthority('can_communication_read_self')")
	public PageResponse<ReceivedAnnouncementResponse> announcements(@RequestParam(defaultValue = "false") boolean unreadOnly,
		@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size, Authentication authentication) {
		return CommunicationPages.of(communications.findAnnouncements(unreadOnly, page, size, authentication.getName()),
			ReceivedAnnouncementResponse::from);
	}

	@PostMapping("/announcements/{announcementId}/read")
	@PreAuthorize("hasAuthority('can_communication_read_self')")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void markAnnouncementRead(@PathVariable UUID announcementId, Authentication authentication) {
		communications.markAnnouncementRead(announcementId, authentication.getName());
	}

	@GetMapping("/communication-summary")
	@PreAuthorize("hasAuthority('can_communication_read_self')")
	public CommunicationSummaryResponse summary(Authentication authentication) {
		var summary = communications.summarize(authentication.getName());
		return new CommunicationSummaryResponse(summary.unreadAnnouncements(), summary.unreadMessages());
	}
}
