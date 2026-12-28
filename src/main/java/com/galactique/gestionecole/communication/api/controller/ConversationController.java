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
import com.galactique.gestionecole.communication.api.dto.ConversationRecipientsResponse;
import com.galactique.gestionecole.communication.api.dto.ConversationResponse;
import com.galactique.gestionecole.communication.api.dto.SendMessageRequest;
import com.galactique.gestionecole.communication.api.dto.StartConversationRequest;
import com.galactique.gestionecole.communication.application.ConversationApplicationService;
import com.galactique.gestionecole.communication.domain.ConversationKind;
import com.galactique.gestionecole.shared.api.dto.PageResponse;

@RestController
@RequestMapping("/api/v1/establishments/{establishmentId}/conversations")
public class ConversationController {
	private final ConversationApplicationService conversations;

	public ConversationController(ConversationApplicationService conversations) {
		this.conversations = conversations;
	}

	@GetMapping
	@PreAuthorize("hasAuthority('can_conversation_read')")
	public PageResponse<ConversationResponse> list(@PathVariable UUID establishmentId,
		@RequestParam(required = false) ConversationKind kind, @RequestParam(defaultValue = "0") int page,
		@RequestParam(defaultValue = "20") int size, Authentication authentication) {
		return CommunicationPages.of(conversations.findPage(establishmentId, kind, page, size, authentication.getName()),
			ConversationResponse::from);
	}

	@GetMapping("/recipients")
	@PreAuthorize("hasAuthority('can_conversation_create')")
	public ConversationRecipientsResponse recipients(@PathVariable UUID establishmentId,
		@RequestParam(required = false) String search, Authentication authentication) {
		return ConversationRecipientsResponse.from(
			conversations.findRecipients(establishmentId, search, authentication.getName()));
	}

	@PostMapping
	@PreAuthorize("hasAuthority('can_conversation_create')")
	@ResponseStatus(HttpStatus.CREATED)
	public ConversationResponse start(@PathVariable UUID establishmentId, @RequestBody StartConversationRequest request,
		Authentication authentication) {
		return ConversationResponse.from(conversations.start(establishmentId, request.toCommand(), authentication.getName()));
	}

	@GetMapping("/{conversationId}/messages")
	@PreAuthorize("hasAuthority('can_conversation_read')")
	public PageResponse<ConversationMessageResponse> messages(@PathVariable UUID establishmentId,
		@PathVariable UUID conversationId, @RequestParam(defaultValue = "0") int page,
		@RequestParam(defaultValue = "20") int size, Authentication authentication) {
		return CommunicationPages.of(conversations.findMessages(establishmentId, conversationId, page, size,
			authentication.getName()), ConversationMessageResponse::from);
	}

	@PostMapping("/{conversationId}/messages")
	@PreAuthorize("hasAuthority('can_conversation_reply')")
	@ResponseStatus(HttpStatus.CREATED)
	public ConversationMessageResponse reply(@PathVariable UUID establishmentId, @PathVariable UUID conversationId,
		@RequestBody SendMessageRequest request, Authentication authentication) {
		return ConversationMessageResponse.from(
			conversations.reply(establishmentId, conversationId, request.body(), request.clientMessageId(), authentication.getName()));
	}

	@PostMapping("/{conversationId}/read")
	@PreAuthorize("hasAuthority('can_conversation_read')")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void markRead(@PathVariable UUID establishmentId, @PathVariable UUID conversationId, Authentication authentication) {
		conversations.markRead(establishmentId, conversationId, authentication.getName());
	}

	@PostMapping("/{conversationId}/close")
	@PreAuthorize("hasAuthority('can_conversation_close')")
	public ConversationResponse close(@PathVariable UUID establishmentId, @PathVariable UUID conversationId,
		Authentication authentication) {
		return ConversationResponse.from(conversations.close(establishmentId, conversationId, authentication.getName()));
	}
}
