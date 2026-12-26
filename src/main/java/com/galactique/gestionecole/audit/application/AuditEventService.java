package com.galactique.gestionecole.audit.application;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;
import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.audit.domain.AuditEventPage;
import com.galactique.gestionecole.audit.domain.AuditEventQuery;
import com.galactique.gestionecole.audit.domain.AuditEventRepository;
import com.galactique.gestionecole.audit.domain.AuditOutcome;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.licenses.domain.LicenseFeature;
import com.galactique.gestionecole.security.application.CallerScopeService;

@Service
@Transactional(readOnly = true)
public class AuditEventService {
	private static final int MAX_PAGE_SIZE = 100;
	private static final int MAX_ACTOR_LENGTH = 254;
	private static final int MAX_ACTION_LENGTH = 100;

	private final AuditEventRepository events;
	private final CallerScopeService callerScope;
	private final LicenseApplicationService licenses;
	private final AuditSettings settings;
	private final Clock clock;

	public AuditEventService(AuditEventRepository events, CallerScopeService callerScope,
		LicenseApplicationService licenses, AuditSettings settings, Clock clock) {
		this.events = events;
		this.callerScope = callerScope;
		this.licenses = licenses;
		this.settings = settings;
		this.clock = clock;
	}

	/** Jours du fuseau {@link #timeZone()}, bornes incluses. */
	public record Filters(LocalDate from, LocalDate to, String actor, String action, AuditOutcome outcome, int page, int size) {
	}

	/** Fuseau dans lequel les dates sont filtrées et doivent être affichées. */
	public ZoneId timeZone() {
		return settings.timeZone();
	}

	public AuditEventPage findForEstablishment(UUID establishmentId, Filters filters, String username) {
		if (!licenses.canAccessFeature(establishmentId, LicenseFeature.SCHOOL_MANAGEMENT, clock.instant())
			|| !callerScope.hasEstablishmentAccess(username, establishmentId)) {
			throw new AccessDeniedException("Establishment is outside caller scope");
		}
		return find(establishmentId, filters);
	}

	/** {@code establishmentId} nul : toute la plateforme, y compris les connexions. */
	public AuditEventPage findForPlatform(UUID establishmentId, Filters filters, String username) {
		callerScope.requirePlatformScope(username);
		return find(establishmentId, filters);
	}

	private AuditEventPage find(UUID establishmentId, Filters filters) {
		String actor = text(filters.actor());
		String action = text(filters.action());
		if (filters.page() < 0 || filters.size() < 1 || filters.size() > MAX_PAGE_SIZE) {
			throw new InvalidAuditQueryException("page must be non-negative and size between 1 and 100");
		}
		if (filters.from() != null && filters.to() != null && filters.to().isBefore(filters.from())) {
			throw new InvalidAuditQueryException("to must not be before from");
		}
		if (actor != null && actor.length() > MAX_ACTOR_LENGTH || action != null && action.length() > MAX_ACTION_LENGTH) {
			throw new InvalidAuditQueryException("actor or action is too long");
		}
		return events.findPage(new AuditEventQuery(establishmentId, settings.startOfDay(filters.from()),
			filters.to() == null ? null : settings.startOfDay(filters.to().plusDays(1)), actor,
			action == null ? null : action.toUpperCase(Locale.ROOT), filters.outcome(), filters.page(), filters.size()));
	}

	private static String text(String value) {
		return value == null || value.isBlank() ? null : value.strip();
	}
}
