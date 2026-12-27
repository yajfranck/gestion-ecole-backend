package com.galactique.gestionecole.communication.application;

import java.time.Clock;
import java.util.Collection;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.communication.domain.AnnouncementReader;
import com.galactique.gestionecole.communication.domain.AnnouncementRepository;
import com.galactique.gestionecole.communication.domain.ConversationViewer;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.licenses.domain.LicenseFeature;
import com.galactique.gestionecole.modules.domain.SchoolModule;
import com.galactique.gestionecole.security.application.AuthorizationResolver;
import com.galactique.gestionecole.security.application.CallerScopeService;
import com.galactique.gestionecole.security.domain.UserAccount;

/** Écoles où un compte communique, comme employé ou comme tuteur, avec la licence propre à chaque côté. */
@Service
@Transactional(readOnly = true)
public class CommunicationScopeService {
	private final AnnouncementRepository announcements;
	private final CallerScopeService callerScope;
	private final AuthorizationResolver authorizations;
	private final LicenseApplicationService licenses;
	private final Clock clock;

	public CommunicationScopeService(AnnouncementRepository announcements, CallerScopeService callerScope,
		AuthorizationResolver authorizations, LicenseApplicationService licenses, Clock clock) {
		this.announcements = announcements;
		this.callerScope = callerScope;
		this.authorizations = authorizations;
		this.licenses = licenses;
		this.clock = clock;
	}

	public AnnouncementReader announcementReader(String username) {
		UUID accountId = callerScope.requireAccount(username).id();
		return new AnnouncementReader(accountId,
			licensed(announcements.findStaffSchools(accountId), LicenseFeature.SCHOOL_MANAGEMENT),
			licensed(announcements.findGuardianSchools(accountId), LicenseFeature.PARENT_PORTAL));
	}

	public ConversationViewer guardianViewer(String username) {
		UUID accountId = callerScope.requireAccount(username).id();
		return new ConversationViewer(ConversationViewer.Side.GUARDIAN, accountId,
			licensed(announcements.findGuardianSchools(accountId), LicenseFeature.PARENT_PORTAL));
	}

	/** Écoles où l'employé a réellement le droit de lire les conversations, relu en base pour chacune. */
	public ConversationViewer staffViewer(String username) {
		UserAccount account = callerScope.requireAccount(username);
		Set<UUID> schools = licensed(announcements.findStaffSchools(account.id()), LicenseFeature.SCHOOL_MANAGEMENT).stream()
			.filter(school -> authorizations.resolve(account, school).contains("can_conversation_read"))
			.collect(Collectors.toUnmodifiableSet());
		return new ConversationViewer(ConversationViewer.Side.SCHOOL, account.id(), schools);
	}

	private Set<UUID> licensed(Collection<UUID> schools, LicenseFeature feature) {
		return schools.stream().filter(school -> licenses.canAccessFeature(school, feature, clock.instant())
				&& licenses.isModuleEnabled(school, SchoolModule.COMMUNICATION))
			.collect(Collectors.toUnmodifiableSet());
	}
}
