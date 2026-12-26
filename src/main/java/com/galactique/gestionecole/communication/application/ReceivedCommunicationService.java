package com.galactique.gestionecole.communication.application;

import java.time.Clock;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.communication.domain.AnnouncementReader;
import com.galactique.gestionecole.communication.domain.AnnouncementRepository;
import com.galactique.gestionecole.communication.domain.ConversationRepository;
import com.galactique.gestionecole.communication.domain.ReceivedAnnouncement;
import com.galactique.gestionecole.communication.domain.Slice;

/** Annonces reçues et compteurs du compte connecté, toutes écoles confondues. */
@Service
public class ReceivedCommunicationService {
	private final AnnouncementRepository announcements;
	private final ConversationRepository conversations;
	private final CommunicationScopeService scopes;
	private final Clock clock;

	public ReceivedCommunicationService(AnnouncementRepository announcements, ConversationRepository conversations,
		CommunicationScopeService scopes, Clock clock) {
		this.announcements = announcements;
		this.conversations = conversations;
		this.scopes = scopes;
		this.clock = clock;
	}

	public record Summary(long unreadAnnouncements, long unreadMessages) {
	}

	@Transactional(readOnly = true)
	public Slice<ReceivedAnnouncement> findAnnouncements(boolean unreadOnly, int page, int size, String username) {
		CommunicationInput.requirePage(page, size);
		return announcements.findReceived(scopes.announcementReader(username), unreadOnly, clock.instant(), page, size);
	}

	/** Hors transaction : deux lectures simultanées de la même annonce ne doivent pas s'annuler. */
	public void markAnnouncementRead(UUID announcementId, String username) {
		AnnouncementReader reader = scopes.announcementReader(username);
		if (!announcements.isReceived(reader, announcementId, clock.instant())) {
			throw new CommunicationNotFoundException();
		}
		announcements.markRead(announcementId, reader.accountId(), clock.instant());
	}

	@Transactional(readOnly = true)
	public Summary summarize(String username) {
		return new Summary(announcements.countUnread(scopes.announcementReader(username), clock.instant()),
			conversations.countUnread(scopes.staffViewer(username)) + conversations.countUnread(scopes.guardianViewer(username)));
	}
}
