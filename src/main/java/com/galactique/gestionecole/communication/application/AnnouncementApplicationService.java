package com.galactique.gestionecole.communication.application;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.communication.domain.Announcement;
import com.galactique.gestionecole.communication.domain.AnnouncementAudience;
import com.galactique.gestionecole.communication.domain.AnnouncementRepository;
import com.galactique.gestionecole.communication.domain.AnnouncementStatus;
import com.galactique.gestionecole.communication.domain.Slice;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.licenses.domain.LicenseFeature;
import com.galactique.gestionecole.security.application.CallerScopeService;

/** Rédaction et diffusion des annonces d'un établissement. */
@Service
public class AnnouncementApplicationService {
	private static final int MAX_TITLE = 160;
	private static final int MAX_BODY = 5000;
	private static final int MAX_CLASSES = 200;

	private final AnnouncementRepository announcements;
	private final CallerScopeService callerScope;
	private final LicenseApplicationService licenses;
	private final Clock clock;

	public AnnouncementApplicationService(AnnouncementRepository announcements, CallerScopeService callerScope,
		LicenseApplicationService licenses, Clock clock) {
		this.announcements = announcements;
		this.callerScope = callerScope;
		this.licenses = licenses;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public Slice<Announcement> findPage(UUID establishmentId, AnnouncementStatus status, int page, int size, String username) {
		requireAccess(establishmentId, username);
		CommunicationInput.requirePage(page, size);
		return announcements.findPage(establishmentId, status, page, size);
	}

	@Transactional
	public Announcement create(UUID establishmentId, AnnouncementCommand command, String username) {
		requireAccess(establishmentId, username);
		if (command.audience() == null) {
			throw new CommunicationValidationException("audience is required");
		}
		Instant now = clock.instant();
		Announcement draft = new Announcement(UUID.randomUUID(), establishmentId, command.academicYearId(),
			CommunicationInput.required(command.title(), "title", MAX_TITLE),
			CommunicationInput.required(command.body(), "body", MAX_BODY), command.audience(),
			classes(command.schoolClassIds()), AnnouncementStatus.DRAFT, null, command.expiresAt(), username, now, now, 0, 0);
		requireValidTarget(draft);
		requireFutureExpiry(draft, now);
		announcements.insert(draft);
		return find(establishmentId, draft.id());
	}

	@Transactional
	public Announcement update(UUID establishmentId, UUID announcementId, AnnouncementCommand command, String username) {
		requireAccess(establishmentId, username);
		Announcement current = lock(establishmentId, announcementId);
		requireStatus(current, AnnouncementStatus.DRAFT);
		Instant now = clock.instant();
		Announcement updated = new Announcement(current.id(), establishmentId,
			command.academicYearId() == null ? current.academicYearId() : command.academicYearId(),
			command.title() == null ? current.title() : CommunicationInput.required(command.title(), "title", MAX_TITLE),
			command.body() == null ? current.body() : CommunicationInput.required(command.body(), "body", MAX_BODY),
			command.audience() == null ? current.audience() : command.audience(),
			command.schoolClassIds() == null ? current.schoolClassIds() : classes(command.schoolClassIds()),
			current.status(), null, command.clearExpiresAt() ? null
				: command.expiresAt() == null ? current.expiresAt() : command.expiresAt(),
			current.createdBy(), current.createdAt(), now, 0, 0);
		requireValidTarget(updated);
		requireFutureExpiry(updated, now);
		announcements.update(updated);
		return find(establishmentId, announcementId);
	}

	@Transactional
	public Announcement publish(UUID establishmentId, UUID announcementId, String username) {
		requireAccess(establishmentId, username);
		Announcement current = lock(establishmentId, announcementId);
		requireStatus(current, AnnouncementStatus.DRAFT);
		Instant now = clock.instant();
		// Une classe ou une année a pu être archivée depuis la rédaction.
		requireValidTarget(current);
		requireFutureExpiry(current, now);
		announcements.update(withStatus(current, AnnouncementStatus.PUBLISHED, now, now));
		return find(establishmentId, announcementId);
	}

	@Transactional
	public Announcement archive(UUID establishmentId, UUID announcementId, String username) {
		requireAccess(establishmentId, username);
		Announcement current = lock(establishmentId, announcementId);
		if (current.status() == AnnouncementStatus.ARCHIVED) {
			throw stateConflict();
		}
		announcements.update(withStatus(current, AnnouncementStatus.ARCHIVED, current.publishedAt(), clock.instant()));
		return find(establishmentId, announcementId);
	}

	/** Annonce émise par un autre module déjà autorisé, pour les tuteurs d'une classe. */
	@Transactional
	public void publishToClassGuardians(UUID establishmentId, UUID academicYearId, UUID schoolClassId, String title,
		String body, String username) {
		Instant now = clock.instant();
		announcements.insert(new Announcement(UUID.randomUUID(), establishmentId, academicYearId, title, body,
			AnnouncementAudience.GUARDIANS, List.of(schoolClassId), AnnouncementStatus.PUBLISHED, now, null, username, now, now, 0, 0));
	}

	private void requireAccess(UUID establishmentId, String username) {
		if (!callerScope.hasEstablishmentAccess(username, establishmentId)
			|| !licenses.canAccessFeature(establishmentId, LicenseFeature.SCHOOL_MANAGEMENT, clock.instant())) {
			throw new AccessDeniedException("Establishment access and SCHOOL_MANAGEMENT entitlement are required");
		}
	}

	private void requireValidTarget(Announcement announcement) {
		if (!announcement.schoolClassIds().isEmpty()
			&& (announcement.audience() != AnnouncementAudience.GUARDIANS || announcement.academicYearId() == null)) {
			throw new CommunicationValidationException("schoolClassIds requires academicYearId and the GUARDIANS audience");
		}
		if (announcement.academicYearId() != null
			&& !announcements.yearExists(announcement.establishmentId(), announcement.academicYearId())) {
			throw new CommunicationNotFoundException();
		}
		if (!announcement.schoolClassIds().isEmpty() && announcements.countClasses(announcement.establishmentId(),
			announcement.schoolClassIds()) != announcement.schoolClassIds().size()) {
			throw new CommunicationNotFoundException();
		}
	}

	private static void requireFutureExpiry(Announcement announcement, Instant now) {
		if (announcement.expiresAt() != null && !announcement.expiresAt().isAfter(now)) {
			throw new CommunicationValidationException("expiresAt must be in the future");
		}
	}

	private static List<UUID> classes(List<UUID> schoolClassIds) {
		if (schoolClassIds == null) {
			return List.of();
		}
		if (schoolClassIds.stream().anyMatch(Objects::isNull) || schoolClassIds.size() > MAX_CLASSES) {
			throw new CommunicationValidationException("schoolClassIds must contain at most " + MAX_CLASSES + " identifiers");
		}
		return schoolClassIds.stream().distinct().toList();
	}

	private Announcement lock(UUID establishmentId, UUID announcementId) {
		if (!announcements.lock(establishmentId, announcementId)) {
			throw new CommunicationNotFoundException();
		}
		return find(establishmentId, announcementId);
	}

	private Announcement find(UUID establishmentId, UUID announcementId) {
		return announcements.find(establishmentId, announcementId).orElseThrow(CommunicationNotFoundException::new);
	}

	private static void requireStatus(Announcement announcement, AnnouncementStatus expected) {
		if (announcement.status() != expected) {
			throw stateConflict();
		}
	}

	private static Announcement withStatus(Announcement a, AnnouncementStatus status, Instant publishedAt, Instant now) {
		return new Announcement(a.id(), a.establishmentId(), a.academicYearId(), a.title(), a.body(), a.audience(),
			a.schoolClassIds(), status, publishedAt, a.expiresAt(), a.createdBy(), a.createdAt(), now, 0, 0);
	}

	private static CommunicationConflictException stateConflict() {
		return new CommunicationConflictException("ANNOUNCEMENT_STATE_CONFLICT",
			"The announcement cannot be changed in its current state");
	}
}
