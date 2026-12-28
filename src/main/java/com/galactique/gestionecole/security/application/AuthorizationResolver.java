package com.galactique.gestionecole.security.application;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.employees.domain.Employee;
import com.galactique.gestionecole.employees.domain.EmployeeRepository;
import com.galactique.gestionecole.establishments.application.EstablishmentVisibilityApplicationService;
import com.galactique.gestionecole.establishments.domain.Establishment;
import com.galactique.gestionecole.modules.domain.SchoolModuleRepository;
import com.galactique.gestionecole.positions.domain.PositionRepository;
import com.galactique.gestionecole.security.domain.DelegatedPermissionSource;
import com.galactique.gestionecole.security.domain.Role;
import com.galactique.gestionecole.security.domain.SecurityDirectoryRepository;
import com.galactique.gestionecole.security.domain.UserAccount;

/** Source unique des permissions effectives, pour l'autorisation des requêtes comme pour l'instantané client. */
@Service
@Transactional(readOnly = true)
public class AuthorizationResolver {
	private final CallerScopeService scope;
	private final EmployeeRepository employees;
	private final SecurityDirectoryRepository directory;
	private final PositionRepository positions;
	private final EstablishmentVisibilityApplicationService visibility;
	private final SchoolModuleRepository modules;
	private final DelegatedPermissionSource delegations;

	public AuthorizationResolver(CallerScopeService scope, EmployeeRepository employees,
		SecurityDirectoryRepository directory, PositionRepository positions,
		EstablishmentVisibilityApplicationService visibility, SchoolModuleRepository modules,
		DelegatedPermissionSource delegations) {
		this.scope = scope;
		this.employees = employees;
		this.directory = directory;
		this.positions = positions;
		this.visibility = visibility;
		this.modules = modules;
		this.delegations = delegations;
	}

	/** Permissions du compte dans un établissement, hors modules coupés pour celui-ci, ou l'union de ses contextes si {@code establishmentId} est nul. */
	public Set<String> resolve(UserAccount account, UUID establishmentId) {
		return resolve(account, establishmentId, employees.findAllByUserAccountId(account.id()));
	}

	/** Droits accordés au compte dans l'établissement, même si un module coupé les suspend : couper un module ne les retire pas. */
	Set<String> resolveIncludingDisabledModules(UserAccount account, UUID establishmentId) {
		return granted(account, establishmentId, employees.findAllByUserAccountId(account.id()));
	}

	public AuthorizationSnapshot snapshot(String username) {
		UserAccount account = scope.requireAccount(username);
		List<Employee> memberships = employees.findAllByUserAccountId(account.id());
		boolean platformScope = scope.hasPlatformScope(username);
		Set<String> platformPermissions = platformScope ? account.roles().stream()
			.filter(role -> role.enabled() && scope.isPlatformRole(role.code()))
			.flatMap(role -> role.permissions().stream()).map(permission -> permission.code())
			.collect(Collectors.toCollection(TreeSet::new)) : Set.of();
		// Un compte plateforme voit tous les établissements : ses droits y viennent de platformPermissions.
		Set<UUID> establishmentIds = platformScope
			? memberships.stream().filter(Employee::enabled).map(Employee::establishmentId).collect(Collectors.toSet())
			: visibility.findAccessible(username).stream().map(Establishment::id).collect(Collectors.toSet());
		Map<UUID, List<String>> establishmentPermissions = new LinkedHashMap<>();
		establishmentIds.stream().sorted().forEach(id ->
			establishmentPermissions.put(id, sorted(resolve(account, id, memberships))));
		return new AuthorizationSnapshot(sorted(resolve(account, null, memberships)), platformScope,
			List.copyOf(platformPermissions), establishmentPermissions,
			platformScope ? modules.findAllDisabled() : modules.findDisabled(establishmentIds));
	}

	private Set<String> resolve(UserAccount account, UUID establishmentId, List<Employee> memberships) {
		Set<String> permissions = granted(account, establishmentId, memberships);
		// Hors de granted() : un droit confié nommément ne doit pas pouvoir être attribué à d'autres par son bénéficiaire.
		permissions.addAll(delegations.findPermissions(memberships.stream()
			.filter(employee -> employee.enabled() && (establishmentId == null || employee.establishmentId().equals(establishmentId)))
			.map(Employee::id).toList()));
		if (establishmentId != null) {
			var disabled = modules.findDisabled(establishmentId);
			permissions.removeIf(permission -> disabled.stream().anyMatch(module -> module.covers(permission)));
		}
		return permissions;
	}

	private Set<String> granted(UserAccount account, UUID establishmentId, List<Employee> memberships) {
		Map<String, Set<UUID>> activeMembershipsByRole = new HashMap<>();
		Set<String> allMemberRoles = new HashSet<>();
		for (Employee employee : memberships) {
			allMemberRoles.addAll(employee.directRoleCodes());
			positions.findByIdAndEstablishmentId(employee.positionId(), employee.establishmentId())
				.ifPresent(position -> allMemberRoles.addAll(position.roleCodes()));
			if (employee.enabled() && (establishmentId == null || employee.establishmentId().equals(establishmentId))) {
				for (String roleCode : employee.roleCodes()) {
					activeMembershipsByRole.computeIfAbsent(roleCode, ignored -> new HashSet<>()).add(employee.establishmentId());
				}
			}
		}
		Set<String> permissions = new HashSet<>();
		var roles = establishmentId == null ? account.roles() : directory.findRolesForEstablishment(establishmentId);
		Set<String> accountRoleCodes = account.roles().stream().map(Role::code).collect(Collectors.toSet());
		for (Role role : roles) {
			if (!role.enabled()) { continue; }
			Set<UUID> memberSchools = activeMembershipsByRole.getOrDefault(role.code(), Set.of());
			boolean memberRole = accountRoleCodes.contains(role.code()) && !memberSchools.isEmpty()
				&& (role.establishmentId() == null || memberSchools.contains(role.establishmentId()));
			boolean globalRole = role.establishmentId() == null && accountRoleCodes.contains(role.code())
				&& !allMemberRoles.contains(role.code());
			if (memberRole || globalRole) {
				role.permissions().forEach(permission -> permissions.add(permission.code()));
			}
		}
		return permissions;
	}

	private static List<String> sorted(Set<String> permissions) {
		return permissions.stream().sorted().toList();
	}
}
