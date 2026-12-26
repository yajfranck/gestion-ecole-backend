package com.galactique.gestionecole.communication.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AnnouncementRepository {
	void insert(Announcement announcement);

	void update(Announcement announcement);

	Optional<Announcement> find(UUID establishmentId, UUID announcementId);

	/** Sérialise les changements d'état d'une même annonce. */
	boolean lock(UUID establishmentId, UUID announcementId);

	Slice<Announcement> findPage(UUID establishmentId, AnnouncementStatus status, int page, int size);

	boolean yearExists(UUID establishmentId, UUID academicYearId);

	/** Classes actives de l'établissement parmi celles demandées. */
	int countClasses(UUID establishmentId, Collection<UUID> schoolClassIds);

	/** Écoles actives où le compte est un employé actif. */
	List<UUID> findStaffSchools(UUID accountId);

	/** Écoles actives où le compte est tuteur d'au moins un enfant actif. */
	List<UUID> findGuardianSchools(UUID accountId);

	Slice<ReceivedAnnouncement> findReceived(AnnouncementReader reader, boolean unreadOnly, Instant now, int page, int size);

	boolean isReceived(AnnouncementReader reader, UUID announcementId, Instant now);

	long countUnread(AnnouncementReader reader, Instant now);

	void markRead(UUID announcementId, UUID accountId, Instant at);
}
