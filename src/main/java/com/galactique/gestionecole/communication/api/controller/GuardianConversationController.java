package com.galactique.gestionecole.communication.api.controller;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.galactique.gestionecole.communication.api.dto.CommunicationPages;
import com.galactique.gestionecole.communication.api.dto.ConversationMessageResponse;
import com.galactique.gestionecole.communication.api.dto.ConversationResponse;
import com.galactique.gestionecole.communication.api.dto.SendMessageRequest;
import com.galactique.gestionecole.communication.api.dto.StartGuardianConversationRequest;
import com.galactique.gestionecole.communication.application.GuardianConversationApplicationService;
import com.galactique.gestionecole.shared.api.dto.PageResponse;

@RestController
@RequestMapping("/api/v1/guardians/me/conversations")
public class GuardianConversationController {
	private final GuardianConversationApplicationService conversations;

	public GuardianConversationController(GuardianConversationApplicationService conversations) {
		this.conversations = conversations;
	}

	@GetMapping
	@PreAuthorize("hasAuthority('can_guardian_read_children')")
	public PageResponse<ConversationResponse> list(@RequestParam(defaultValue = "0") int page,
		@RequestParam(defaultValue = "20") int size, Authentication authentication) {
		return CommunicationPages.of(conversations.findPage(page, size, authentication.getName()), ConversationResponse::from);
	}

	@PostMapping
	@PreAuthorize("hasAuthority('can_guardian_read_children')")
	@ResponseStatus(HttpStatus.CREATED)
	public ConversationResponse start(@RequestBody StartGuardianConversationRequest request, Authentication authentication) {
		return ConversationResponse.from(conversations.start(request.establishmentId(), request.studentId(),
			request.subject(), request.body(), request.clientMessageId(), authentication.getName()));
	}

	@GetMapping("/{conversationId}/messages")
	@PreAuthorize("hasAuthority('can_guardian_read_children')")
	public PageResponse<ConversationMessageResponse> messages(@PathVariable UUID conversationId,
		@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size, Authentication authentication) {
		return CommunicationPages.of(conversations.findMessages(conversationId, page, size, authentication.getName()),
			ConversationMessageResponse::from);
	}

	@PostMapping("/{conversationId}/messages")
	@PreAuthorize("hasAuthority('can_guardian_read_children')")
	@ResponseStatus(HttpStatus.CREATED)
	public ConversationMessageResponse reply(@PathVariable UUID conversationId, @RequestBody SendMessageRequest request,
		Authentication authentication) {
		return ConversationMessageResponse.from(
			conversations.reply(conversationId, request.body(), request.clientMessageId(), authentication.getName()));
	}

	@PostMapping("/{conversationId}/read")
	@PreAuthorize("hasAuthority('can_guardian_read_children')")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void markRead(@PathVariable UUID conversationId, Authentication authentication) {
		conversations.markRead(conversationId, authentication.getName());
	}
}
