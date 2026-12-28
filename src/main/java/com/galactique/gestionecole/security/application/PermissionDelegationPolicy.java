package com.galactique.gestionecole.security.application;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.employees.domain.Employee;
import com.galactique.gestionecole.employees.domain.EmployeeRepository;
import com.galactique.gestionecole.security.domain.Role;
import com.galactique.gestionecole.security.domain.SecurityDirectoryRepository;
import com.galactique.gestionecole.security.domain.UserAccount;

/**
 * Borne les droits qu'un membre d'une école peut accorder. Le périmètre plateforme et l'administrateur de l'école ne
 * sont pas limités ici ; les permissions réservées à la plateforme sont refusées par ailleurs.
 */
@Service
@Transactional(readOnly = true)
public class PermissionDelegationPolicy {
	private static final String ADMINISTRATOR = "ESTABLISHMENT_ADMIN";
	/** Droits qui permettent d'en obtenir d'autres : les transmettre exige de les détenir. */
	private static final Set<String> MANAGEMENT_PERMISSIONS = Set.of("can_role_create", "can_role_update",
		"can_position_create", "can_position_assign_roles", "can_employee_create", "can_employee_update",
		"can_employee_assign_roles");

	private final CallerScopeService scope;
	private final AuthorizationResolver authorizations;
	private final EmployeeRepository employees;
	private final SecurityDirectoryRepository directory;

	public PermissionDelegationPolicy(CallerScopeService scope, AuthorizationResolver authorizations,
		EmployeeRepository employees, SecurityDirectoryRepository directory) {
		this.scope = scope;
		this.authorizations = authorizations;
		this.employees = employees;
		this.directory = directory;
	}

	/** Composer un rôle : chaque permission ajoutée doit être détenue. */
	public void requirePermissions(String username, UUID establishmentId, Collection<String> permissions) {
		if (!permissions.isEmpty() && !unrestricted(username, establishmentId)
			&& !held(username, establishmentId).containsAll(permissions)) {
			throw new PermissionNotHeldException();
		}
	}

	/** Donner des rôles à un poste, ou prendre soi-même un poste : toutes leurs permissions doivent être détenues. */
	public void requireRoles(String username, UUID establishmentId, Set<String> roleCodes) {
		check(username, establishmentId, roleCodes, false);
	}

	/**
	 * Placer une autre personne sur un poste existant. Le gestionnaire du personnel n'a pas les droits de chaque métier :
	 * seuls le rôle d'administrateur et les droits de gestion des accès sont contrôlés.
	 */
	public void requireAssignment(String username, UUID establishmentId, Set<String> roleCodes) {
		check(username, establishmentId, roleCodes, true);
	}

	private void check(String username, UUID establishmentId, Set<String> roleCodes, boolean managementOnly) {
		if (roleCodes.isEmpty() || unrestricted(username, establishmentId)) {
			return;
		}
		if (roleCodes.contains(ADMINISTRATOR)) {
			throw new PermissionNotHeldException();
		}
		Set<String> granted = directory.findRolesForEstablishment(establishmentId).stream()
			.filter(role -> roleCodes.contains(role.code())).map(Role::permissions).flatMap(Set::stream)
			.map(permission -> permission.code())
			.filter(code -> !managementOnly || MANAGEMENT_PERMISSIONS.contains(code)).collect(Collectors.toSet());
		if (!held(username, establishmentId).containsAll(granted)) {
			throw new PermissionNotHeldException();
		}
	}

	private Set<String> held(String username, UUID establishmentId) {
		return authorizations.resolveIncludingDisabledModules(scope.requireAccount(username), establishmentId);
	}

	private boolean unrestricted(String username, UUID establishmentId) {
		if (scope.hasPlatformScope(username)) {
			return true;
		}
		UserAccount account = scope.requireAccount(username);
		return account.roles().stream().anyMatch(role -> role.enabled() && ADMINISTRATOR.equals(role.code()))
			&& employees.findByUserAccountIdAndEstablishmentId(account.id(), establishmentId).filter(Employee::enabled)
				.filter(employee -> employee.roleCodes().contains(ADMINISTRATOR)).isPresent();
	}
}
