package com.galactique.gestionecole.guardians.infrastructure.persistence;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

public interface GuardianInvitationJpaRepository extends JpaRepository<GuardianInvitationEntity, UUID> {
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select invitation from GuardianInvitationEntity invitation where invitation.tokenHash = :tokenHash")
	Optional<GuardianInvitationEntity> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

	@Modifying
	@Query("""
		delete from GuardianInvitationEntity invitation
		where invitation.guardianId = :guardianId and invitation.acceptedAt is null
			and exists (select guardian.id from GuardianEntity guardian
				where guardian.id = :guardianId and (guardian.email is null or guardian.email <> :newEmail))
		""")
	void deletePendingIfEmailChanges(@Param("guardianId") UUID guardianId, @Param("newEmail") String newEmail);

	@Modifying
	@Query("delete from GuardianInvitationEntity invitation where invitation.guardianId = :guardianId and invitation.acceptedAt is null")
	void deletePendingByGuardianId(@Param("guardianId") UUID guardianId);

	@Modifying
	@Query("delete from GuardianInvitationEntity invitation where invitation.guardianId = :guardianId and invitation.id <> :sentId "
		+ "and invitation.acceptedAt is null and invitation.createdAt <= :sentAt")
	void deletePendingBefore(@Param("guardianId") UUID guardianId, @Param("sentId") UUID sentId,
		@Param("sentAt") java.time.Instant sentAt);
}
