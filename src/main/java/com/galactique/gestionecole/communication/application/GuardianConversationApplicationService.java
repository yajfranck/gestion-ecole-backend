package com.galactique.gestionecole.communication.application;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.communication.domain.Conversation;
import com.galactique.gestionecole.communication.domain.ConversationKind;
import com.galactique.gestionecole.communication.domain.ConversationMessage;
import com.galactique.gestionecole.communication.domain.ConversationRepository;
import com.galactique.gestionecole.communication.domain.ConversationViewer;
import com.galactique.gestionecole.communication.domain.Slice;
import com.galactique.gestionecole.guardians.application.GuardianApplicationService;
import com.galactique.gestionecole.guardians.application.GuardianNotFoundException;
import com.galactique.gestionecole.guardians.domain.Guardian;
import com.galactique.gestionecole.guardians.domain.GuardianRepository;
import com.galactique.gestionecole.students.domain.Student;
import com.galactique.gestionecole.subscriptions.application.SubscriptionAccessService;

/** Messagerie côté tuteur, limitée aux enfants actuellement liés et aux écoles ouvrant le portail parent. */
@Service
public class GuardianConversationApplicationService {
	private final ConversationRepository conversations;
	private final CommunicationScopeService scopes;
	private final GuardianApplicationService guardianService;
	private final GuardianRepository guardians;
	private final SubscriptionAccessService subscriptionAccess;
	private final Clock clock;

	public GuardianConversationApplicationService(ConversationRepository conversations, CommunicationScopeService scopes,
		GuardianApplicationService guardianService, GuardianRepository guardians,
		SubscriptionAccessService subscriptionAccess, Clock clock) {
		this.conversations = conversations;
		this.scopes = scopes;
		this.guardianService = guardianService;
		this.guardians = guardians;
		this.subscriptionAccess = subscriptionAccess;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public Slice<Conversation> findPage(int page, int size, String username) {
		CommunicationInput.requirePage(page, size);
		return conversations.findPage(scopes.guardianViewer(username), null, page, size);
	}

	@Transactional
	public Conversation start(UUID establishmentId, UUID studentId, String subject, String body, UUID clientMessageId,
		String username) {
		if (establishmentId == null || studentId == null) {
			throw new CommunicationValidationException("establishmentId and studentId are required");
		}
		String title = CommunicationInput.required(subject, "subject", ConversationApplicationService.MAX_SUBJECT);
		String text = CommunicationInput.required(body, "body", ConversationApplicationService.MAX_BODY);
		Student student;
		try {
			student = guardianService.findLinkedChild(username, studentId);
		} catch (GuardianNotFoundException exception) {
			throw new CommunicationNotFoundException();
		}
		if (!student.establishmentId().equals(establishmentId)) {
			throw new CommunicationNotFoundException();
		}
		ConversationViewer viewer = scopes.guardianViewer(username);
		if (!viewer.schools().contains(establishmentId)) {
			throw new AccessDeniedException("PARENT_PORTAL entitlement is required");
		}
		subscriptionAccess.requireWritable(establishmentId);
		Guardian guardian = guardian(viewer);
		var sent = ConversationApplicationService.replayedStart(conversations, viewer, clientMessageId, title, text, studentId,
			guardian.id());
		if (sent.isPresent()) {
			return sent.get();
		}
		UUID id = UUID.randomUUID();
		Instant now = clock.instant();
		conversations.insert(id, establishmentId, ConversationKind.SCHOOL_GUARDIAN, title, studentId, guardian.id(), List.of(), now);
		ConversationApplicationService.insertMessage(conversations, viewer, id, UUID.randomUUID(), clientMessageId, name(guardian),
			text, now);
		return ConversationApplicationService.find(conversations, viewer, id);
	}

	@Transactional(readOnly = true)
	public Slice<ConversationMessage> findMessages(UUID conversationId, int page, int size, String username) {
		CommunicationInput.requirePage(page, size);
		ConversationViewer viewer = scopes.guardianViewer(username);
		ConversationApplicationService.find(conversations, viewer, conversationId);
		return conversations.findMessages(viewer, conversationId, page, size);
	}

	@Transactional
	public ConversationMessage reply(UUID conversationId, String body, UUID clientMessageId, String username) {
		String text = CommunicationInput.required(body, "body", ConversationApplicationService.MAX_BODY);
		ConversationViewer viewer = scopes.guardianViewer(username);
		requireWritable(viewer, conversationId);
		var sent = ConversationApplicationService.replayedReply(conversations, viewer, conversationId, clientMessageId, text);
		if (sent.isPresent()) {
			return sent.get();
		}
		ConversationApplicationService.lockOpen(conversations, viewer, conversationId);
		return ConversationApplicationService.append(conversations, viewer, conversationId, clientMessageId, name(guardian(viewer)),
			text, clock.instant());
	}

	@Transactional
	public void markRead(UUID conversationId, String username) {
		ConversationViewer viewer = scopes.guardianViewer(username);
		// Un accusé de lecture ne modifie pas les données de l'école : il reste permis en lecture seule.
		ConversationApplicationService.find(conversations, viewer, conversationId);
		conversations.lock(conversationId);
		conversations.markRead(conversationId, viewer.accountId());
	}

	/** Ces routes ne portent pas l'établissement : la lecture seule est contrôlée une fois la conversation trouvée. */
	private void requireWritable(ConversationViewer viewer, UUID conversationId) {
		subscriptionAccess.requireWritable(
			ConversationApplicationService.find(conversations, viewer, conversationId).establishmentId());
	}

	private Guardian guardian(ConversationViewer viewer) {
		return guardians.findByUserAccountId(viewer.accountId()).filter(Guardian::enabled)
			.orElseThrow(CommunicationNotFoundException::new);
	}

	private static String name(Guardian guardian) {
		return guardian.firstName() + " " + guardian.lastName();
	}
}
