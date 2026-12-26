package com.galactique.gestionecole.communication.application;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.communication.domain.Conversation;
import com.galactique.gestionecole.communication.domain.ConversationKind;
import com.galactique.gestionecole.communication.domain.ConversationMessage;
import com.galactique.gestionecole.communication.domain.ConversationRecipients;
import com.galactique.gestionecole.communication.domain.ConversationRepository;
import com.galactique.gestionecole.communication.domain.ConversationViewer;
import com.galactique.gestionecole.communication.domain.Slice;
import com.galactique.gestionecole.employees.domain.Employee;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.licenses.domain.LicenseFeature;
import com.galactique.gestionecole.security.application.CallerScopeService;

/**
 * Messagerie côté école. Seul un employé actif de l'école y accède : le périmètre plateforme ne suffit pas à lire la
 * correspondance avec les familles, et aucun droit n'ouvre une conversation interne à un non-participant.
 */
@Service
public class ConversationApplicationService {
	static final int MAX_SUBJECT = 160;
	static final int MAX_BODY = 4000;
	private static final int MAX_PARTICIPANTS = 50;
	private static final int MAX_RECIPIENTS = 20;
	private static final int MAX_SEARCH = 100;

	private final ConversationRepository conversations;
	private final CallerScopeService callerScope;
	private final LicenseApplicationService licenses;
	private final Clock clock;

	public ConversationApplicationService(ConversationRepository conversations, CallerScopeService callerScope,
		LicenseApplicationService licenses, Clock clock) {
		this.conversations = conversations;
		this.callerScope = callerScope;
		this.licenses = licenses;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public Slice<Conversation> findPage(UUID establishmentId, ConversationKind kind, int page, int size, String username) {
		Employee member = requireMember(establishmentId, username);
		CommunicationInput.requirePage(page, size);
		return conversations.findPage(viewer(member), kind, page, size);
	}

	@Transactional(readOnly = true)
	public ConversationRecipients findRecipients(UUID establishmentId, String search, String username) {
		Employee member = requireMember(establishmentId, username);
		String normalized = search == null || search.isBlank() ? null : search.strip();
		if (normalized != null && normalized.length() > MAX_SEARCH) {
			throw new CommunicationValidationException("search must not exceed " + MAX_SEARCH + " characters");
		}
		return conversations.findRecipients(establishmentId, member.id(), normalized, MAX_RECIPIENTS);
	}

	@Transactional
	public Conversation start(UUID establishmentId, StartConversationCommand command, String username) {
		Employee member = requireMember(establishmentId, username);
		if (command.kind() == null) {
			throw new CommunicationValidationException("kind is required");
		}
		String subject = CommunicationInput.required(command.subject(), "subject", MAX_SUBJECT);
		String body = CommunicationInput.required(command.body(), "body", MAX_BODY);
		boolean withGuardian = command.kind() == ConversationKind.SCHOOL_GUARDIAN;
		Set<UUID> participants = Set.of();
		if (withGuardian) {
			requireGuardianTarget(establishmentId, command);
		} else {
			participants = requireParticipants(establishmentId, command, member);
		}
		UUID id = UUID.randomUUID();
		Instant now = clock.instant();
		conversations.insert(id, establishmentId, command.kind(), subject, withGuardian ? command.studentId() : null,
			withGuardian ? command.guardianId() : null, participants, now);
		conversations.insertMessage(id, UUID.randomUUID(), member.userAccountId(), name(member), true, body, now);
		return find(viewer(member), id);
	}

	@Transactional(readOnly = true)
	public Slice<ConversationMessage> findMessages(UUID establishmentId, UUID conversationId, int page, int size,
		String username) {
		ConversationViewer viewer = viewer(requireMember(establishmentId, username));
		CommunicationInput.requirePage(page, size);
		find(viewer, conversationId);
		return conversations.findMessages(viewer, conversationId, page, size);
	}

	@Transactional
	public ConversationMessage reply(UUID establishmentId, UUID conversationId, String body, String username) {
		Employee member = requireMember(establishmentId, username);
		ConversationViewer viewer = viewer(member);
		String text = CommunicationInput.required(body, "body", MAX_BODY);
		Conversation conversation = lockOpen(viewer, conversationId);
		if (conversation.kind() == ConversationKind.SCHOOL_GUARDIAN && !conversations.isReachableGuardian(establishmentId,
			conversation.guardianId(), conversation.studentId())) {
			throw new CommunicationConflictException("CONVERSATION_GUARDIAN_UNREACHABLE",
				"The guardian no longer has access to this student");
		}
		return append(viewer, conversationId, name(member), text);
	}

	@Transactional
	public void markRead(UUID establishmentId, UUID conversationId, String username) {
		ConversationViewer viewer = viewer(requireMember(establishmentId, username));
		find(viewer, conversationId);
		conversations.lock(conversationId);
		conversations.markRead(conversationId, viewer.accountId());
	}

	@Transactional
	public Conversation close(UUID establishmentId, UUID conversationId, String username) {
		ConversationViewer viewer = viewer(requireMember(establishmentId, username));
		lockOpen(viewer, conversationId);
		conversations.close(conversationId, username, clock.instant());
		return find(viewer, conversationId);
	}

	private Conversation lockOpen(ConversationViewer viewer, UUID conversationId) {
		return lockOpen(conversations, viewer, conversationId);
	}

	private ConversationMessage append(ConversationViewer viewer, UUID conversationId, String senderName, String body) {
		return append(conversations, viewer, conversationId, senderName, body, clock.instant());
	}

	/** L'accès est contrôlé avant de verrouiller, puis l'état est relu sous le verrou. */
	static Conversation lockOpen(ConversationRepository conversations, ConversationViewer viewer, UUID conversationId) {
		find(conversations, viewer, conversationId);
		conversations.lock(conversationId);
		Conversation conversation = find(conversations, viewer, conversationId);
		if (conversation.closed()) {
			throw new CommunicationConflictException("CONVERSATION_CLOSED", "The conversation is closed");
		}
		return conversation;
	}

	/** Répondre vaut lecture des messages précédents. */
	static ConversationMessage append(ConversationRepository conversations, ConversationViewer viewer, UUID conversationId,
		String senderName, String body, Instant now) {
		UUID messageId = UUID.randomUUID();
		conversations.insertMessage(conversationId, messageId, viewer.accountId(), senderName, viewer.fromSchool(), body, now);
		conversations.markRead(conversationId, viewer.accountId());
		return conversations.findMessage(viewer, conversationId, messageId).orElseThrow(CommunicationNotFoundException::new);
	}

	static Conversation find(ConversationRepository conversations, ConversationViewer viewer, UUID conversationId) {
		return conversations.find(viewer, conversationId).orElseThrow(CommunicationNotFoundException::new);
	}

	private Conversation find(ConversationViewer viewer, UUID conversationId) {
		return find(conversations, viewer, conversationId);
	}

	private void requireGuardianTarget(UUID establishmentId, StartConversationCommand command) {
		if (command.studentId() == null || command.guardianId() == null
			|| command.employeeIds() != null && !command.employeeIds().isEmpty()) {
			throw new CommunicationValidationException("SCHOOL_GUARDIAN requires studentId and guardianId, without employeeIds");
		}
		if (!conversations.isReachableGuardian(establishmentId, command.guardianId(), command.studentId())) {
			throw new CommunicationNotFoundException();
		}
	}

	private Set<UUID> requireParticipants(UUID establishmentId, StartConversationCommand command, Employee member) {
		if (command.studentId() != null || command.guardianId() != null || command.employeeIds() == null
			|| command.employeeIds().stream().anyMatch(Objects::isNull)) {
			throw new CommunicationValidationException("INTERNAL requires employeeIds, without studentId or guardianId");
		}
		Set<UUID> participants = new LinkedHashSet<>(command.employeeIds());
		participants.add(member.id());
		if (participants.size() < 2 || participants.size() > MAX_PARTICIPANTS) {
			throw new CommunicationValidationException("INTERNAL requires 1 to " + (MAX_PARTICIPANTS - 1) + " other employees");
		}
		if (conversations.countReachableEmployees(establishmentId, participants) != participants.size()) {
			throw new CommunicationNotFoundException();
		}
		return participants;
	}

	private Employee requireMember(UUID establishmentId, String username) {
		if (!callerScope.hasEstablishmentAccess(username, establishmentId)
			|| !licenses.canAccessFeature(establishmentId, LicenseFeature.SCHOOL_MANAGEMENT, clock.instant())) {
			throw new AccessDeniedException("Establishment membership and SCHOOL_MANAGEMENT entitlement are required");
		}
		return callerScope.requireMember(username, establishmentId);
	}

	private static ConversationViewer viewer(Employee member) {
		return new ConversationViewer(ConversationViewer.Side.SCHOOL, member.userAccountId(), Set.of(member.establishmentId()));
	}

	private static String name(Employee member) {
		return member.firstName() + " " + member.lastName();
	}
}
