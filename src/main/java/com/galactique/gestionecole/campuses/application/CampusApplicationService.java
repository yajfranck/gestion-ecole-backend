package com.galactique.gestionecole.campuses.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.campuses.domain.Campus;
import com.galactique.gestionecole.campuses.domain.CampusRepository;
import com.galactique.gestionecole.campuses.domain.CampusSummary;
import com.galactique.gestionecole.employees.application.EmployeeAccessDeniedException;
import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.employees.application.EmployeeApplicationService;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.licenses.domain.LicenseFeature;
import com.galactique.gestionecole.subscriptions.application.SubscriptionQuotaService;

/** Campus d'un établissement, réservés aux offres comprenant {@link LicenseFeature#MULTI_CAMPUS}. */
@Service
public class CampusApplicationService {
	private final CampusRepository campuses;
	private final EmployeeApplicationService employees;
	private final LicenseApplicationService licenses;
	private final SubscriptionQuotaService subscriptionQuotas;
	private final Clock clock;

	public CampusApplicationService(CampusRepository campuses, EmployeeApplicationService employees,
		LicenseApplicationService licenses, SubscriptionQuotaService subscriptionQuotas, Clock clock) {
		this.subscriptionQuotas = subscriptionQuotas;
		this.campuses = campuses;
		this.employees = employees;
		this.licenses = licenses;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public List<Campus> findAll(UUID establishmentId, boolean includeArchived, EmployeeActor actor) {
		requireAccess(establishmentId, actor);
		return campuses.findAll(establishmentId, includeArchived);
	}

	@Transactional(readOnly = true)
	public List<CampusSummary> summarize(UUID establishmentId, UUID academicYearId, EmployeeActor actor) {
		requireAccess(establishmentId, actor);
		if (!campuses.academicYearExists(establishmentId, academicYearId)) {
			throw new CampusNotFoundException();
		}
		return campuses.summarize(establishmentId, academicYearId);
	}

	@Transactional
	public Campus create(UUID establishmentId, CampusCommand command, EmployeeActor actor) {
		requireAccess(establishmentId, actor);
		String code = normalizeCode(command.code());
		requireFreeCode(establishmentId, code, null);
		subscriptionQuotas.requireCampusCapacity(establishmentId, 1);
		Instant now = clock.instant();
		Campus campus = new Campus(UUID.randomUUID(), establishmentId, code, command.name().strip(),
			optional(command.address()), optional(command.city()), optional(command.phone()), true, now, now);
		try {
			campuses.insert(campus);
		} catch (DataIntegrityViolationException exception) {
			throw codeConflict();
		}
		return campus;
	}

	@Transactional
	public Campus update(UUID establishmentId, UUID campusId, CampusCommand command, EmployeeActor actor) {
		requireAccess(establishmentId, actor);
		Campus current = requireActiveForUpdate(establishmentId, campusId);
		String code = command.code() == null ? current.code() : normalizeCode(command.code());
		requireFreeCode(establishmentId, code, campusId);
		Campus updated = new Campus(campusId, establishmentId, code,
			command.name() == null ? current.name() : command.name().strip(),
			command.address() == null ? current.address() : optional(command.address()),
			command.city() == null ? current.city() : optional(command.city()),
			command.phone() == null ? current.phone() : optional(command.phone()),
			true, current.createdAt(), clock.instant());
		try {
			campuses.update(updated);
		} catch (DataIntegrityViolationException exception) {
			throw codeConflict();
		}
		return updated;
	}

	@Transactional
	public void archive(UUID establishmentId, UUID campusId, EmployeeActor actor) {
		requireAccess(establishmentId, actor);
		Campus current = requireActiveForUpdate(establishmentId, campusId);
		if (campuses.isUsedInOpenYear(establishmentId, campusId, LocalDate.now(clock))) {
			throw new CampusConflictException("The campus still has classrooms in an open academic year");
		}
		campuses.update(new Campus(current.id(), establishmentId, current.code(), current.name(), current.address(),
			current.city(), current.phone(), false, current.createdAt(), clock.instant()));
	}

	/**
	 * Contrôle un rattachement de salle déjà autorisé par l'appelant : la licence doit couvrir les campus et le
	 * campus être actif dans l'établissement. Le campus reste verrouillé jusqu'à la fin de la transaction.
	 */
	@Transactional
	public void requireAssignable(UUID establishmentId, UUID campusId) {
		requireFeature(establishmentId);
		requireActiveForUpdate(establishmentId, campusId);
	}

	/** Reprise d'année : un campus actif est conservé, un campus archivé est abandonné. */
	@Transactional
	public UUID keepIfActive(UUID establishmentId, UUID campusId) {
		return campusId == null ? null : campuses.findForUpdate(establishmentId, campusId)
			.filter(Campus::enabled).map(Campus::id).orElse(null);
	}

	/** Noms pour l'affichage des salles, campus archivés compris ; l'accès est contrôlé par l'appelant. */
	@Transactional(readOnly = true)
	public Map<UUID, String> findNames(UUID establishmentId) {
		return campuses.findAll(establishmentId, true).stream()
			.collect(Collectors.toUnmodifiableMap(Campus::id, Campus::name));
	}

	private Campus requireActiveForUpdate(UUID establishmentId, UUID campusId) {
		return campuses.findForUpdate(establishmentId, campusId).filter(Campus::enabled)
			.orElseThrow(CampusNotFoundException::new);
	}

	/** Un code archivé reste réservé : il désigne encore les salles des années terminées. */
	private void requireFreeCode(UUID establishmentId, String code, UUID exceptId) {
		if (campuses.codeExists(establishmentId, code, exceptId)) {
			throw codeConflict();
		}
	}

	private static CampusConflictException codeConflict() {
		return new CampusConflictException("Campus code already exists in this establishment, possibly on an archived campus");
	}

	private void requireAccess(UUID establishmentId, EmployeeActor actor) {
		requireFeature(establishmentId);
		try {
			if (employees.findEstablishments(actor).stream()
				.noneMatch(establishment -> establishment.enabled() && establishment.id().equals(establishmentId))) {
				throw new CampusNotFoundException();
			}
		} catch (EmployeeAccessDeniedException exception) {
			throw new CampusAccessDeniedException();
		}
	}

	private void requireFeature(UUID establishmentId) {
		if (!licenses.canAccessFeature(establishmentId, LicenseFeature.MULTI_CAMPUS, clock.instant())) {
			throw new CampusAccessDeniedException();
		}
	}

	private static String normalizeCode(String code) {
		return code.strip().toUpperCase(Locale.ROOT);
	}

	private static String optional(String value) {
		return value == null || value.isBlank() ? null : value.strip();
	}
}
