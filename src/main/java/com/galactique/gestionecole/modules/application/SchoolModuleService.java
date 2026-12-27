package com.galactique.gestionecole.modules.application;

import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.establishments.application.EstablishmentApplicationService;
import com.galactique.gestionecole.establishments.application.EstablishmentNotFoundException;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.modules.domain.SchoolModule;
import com.galactique.gestionecole.modules.domain.SchoolModuleRepository;
import com.galactique.gestionecole.modules.domain.SchoolModuleRepository.School;
import com.galactique.gestionecole.security.application.CallerScopeService;
import com.galactique.gestionecole.shared.ResultPage;

/** Activation des modules par école, réservée à la plateforme. */
@Service
public class SchoolModuleService {
	public record ModuleState(SchoolModule module, boolean enabled, boolean licensed) { }

	public record SchoolModules(School school, List<ModuleState> modules) { }

	private final SchoolModuleRepository modules;
	private final LicenseApplicationService licenses;
	private final EstablishmentApplicationService establishments;
	private final CallerScopeService callerScope;
	private final Clock clock;

	public SchoolModuleService(SchoolModuleRepository modules, LicenseApplicationService licenses,
		EstablishmentApplicationService establishments, CallerScopeService callerScope, Clock clock) {
		this.modules = modules;
		this.licenses = licenses;
		this.establishments = establishments;
		this.callerScope = callerScope;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public ResultPage<SchoolModules> findAll(String search, int page, int size, String username) {
		callerScope.requirePlatformScope(username);
		if (!ResultPage.accepts(page, size, search)) {
			throw new InvalidModuleRequestException("Invalid page, size or search");
		}
		var schools = modules.findSchools(search, page, size);
		var disabled = modules.findDisabled(schools.content().stream().map(School::id).toList());
		Instant now = clock.instant();
		return schools.map(school -> {
			var features = licenses.findActiveFeatures(school.id(), now);
			var off = disabled.getOrDefault(school.id(), Set.of());
			return new SchoolModules(school, Arrays.stream(SchoolModule.values())
				.map(module -> new ModuleState(module, !off.contains(module), features.contains(module.feature()))).toList());
		});
	}

	/** Tout ou rien : une école inconnue ou fermée annule l'ensemble. Les modules non cités ne changent pas. */
	@Transactional
	public void update(Set<UUID> establishmentIds, Set<SchoolModule> enabled, Set<SchoolModule> disabled, String username) {
		callerScope.requirePlatformScope(username);
		if (enabled.isEmpty() && disabled.isEmpty()) {
			throw new InvalidModuleRequestException("At least one module is required");
		}
		if (!Collections.disjoint(enabled, disabled)) {
			throw new InvalidModuleRequestException("A module cannot be both enabled and disabled");
		}
		Instant now = clock.instant();
		// Ordre constant : deux mises à jour groupées concurrentes ne peuvent pas s'interbloquer.
		for (UUID id : new TreeSet<>(establishmentIds)) {
			if (!establishments.lockForLicenseManagement(id).enabled()) {
				throw new EstablishmentNotFoundException();
			}
			enabled.forEach(module -> modules.save(id, module, true, username, now));
			disabled.forEach(module -> modules.save(id, module, false, username, now));
		}
	}
}
