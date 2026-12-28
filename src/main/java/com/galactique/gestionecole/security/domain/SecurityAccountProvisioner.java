package com.galactique.gestionecole.security.domain;

import java.util.UUID;
import java.util.Set;

public interface SecurityAccountProvisioner {
	PasswordChangeResult changePassword(String username, String currentPassword, String newPassword);

	/**
	 * Remplace le mot de passe sans connaître l'ancien et ferme les sessions. Retourne faux, sans rien changer, si le
	 * compte est fermé, verrouillé ou n'utilise plus {@code expectedUsername}.
	 */
	boolean resetPassword(UUID userAccountId, String expectedUsername, String newPassword);

	UUID createGuardianAccount(String username, String rawPassword);

	void addGuardianRole(UUID userAccountId);

	UUID createTechnicalAdminAccount(String username, String rawPassword);

	/** Retire le rôle et ferme les sessions. Le compte n'est fermé que s'il n'a pas d'autre rôle. */
	void revokeTechnicalAdminAccess(UUID userAccountId);

	void restoreTechnicalAdminAccess(UUID userAccountId);

	UUID createEmployeeAccount(String username, String rawPassword, Set<String> effectiveRoleCodes);

	/**
	 * Remplace les rôles issus des emplois du compte. Les rôles indépendants d'un emploi (tuteur, périmètre
	 * plateforme) et ceux de {@code otherMembershipRoleCodes} déjà portés par le compte sont conservés.
	 */
	void updateEmployeeAccount(UUID userAccountId, String username, Set<String> effectiveRoleCodes,
		Set<String> otherMembershipRoleCodes);

	/** Même règle de conservation que {@link #updateEmployeeAccount}, sans changer l'identifiant. */
	void updateEmployeeRoles(UUID userAccountId, Set<String> effectiveRoleCodes, Set<String> otherMembershipRoleCodes);

	void addEmployeeRoles(UUID userAccountId, Set<String> roleCodes);

	/**
	 * Retire l'accès lié à un emploi désactivé. Le compte n'est fermé que s'il ne sert plus à rien d'autre :
	 * ni autre emploi actif, ni portail tuteur, ni périmètre plateforme.
	 */
	void revokeEmployeeAccess(UUID userAccountId, Set<String> otherMembershipRoleCodes);

	/** Rouvre le compte si nécessaire et lui rend les rôles de l'emploi réactivé ou nouvellement rattaché. */
	void restoreEmployeeAccess(UUID userAccountId, Set<String> effectiveRoleCodes, Set<String> otherMembershipRoleCodes);
}
