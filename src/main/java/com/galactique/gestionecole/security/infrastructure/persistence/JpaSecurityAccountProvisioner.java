package com.galactique.gestionecole.security.infrastructure.persistence;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.time.Instant;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.security.domain.Role;
import com.galactique.gestionecole.security.domain.SecurityAccountProvisioner;
import com.galactique.gestionecole.security.domain.PasswordChangeResult;
import com.galactique.gestionecole.security.domain.PasswordResetRepository;

@Service
public class JpaSecurityAccountProvisioner implements SecurityAccountProvisioner {
	private static final String EMPLOYEE_SECURITY_ACCOUNT_NOT_FOUND = "Employee security account was not found";

	private final UserAccountJpaRepository userAccountJpaRepository;
	private final RoleJpaRepository roleJpaRepository;
	private final RefreshTokenJpaRepository refreshTokenJpaRepository;
	private final PasswordResetRepository passwordResets;
	private final PasswordEncoder passwordEncoder;

	public JpaSecurityAccountProvisioner(
		UserAccountJpaRepository userAccountJpaRepository,
		RoleJpaRepository roleJpaRepository,
		RefreshTokenJpaRepository refreshTokenJpaRepository,
		PasswordResetRepository passwordResets,
		PasswordEncoder passwordEncoder) {
		this.userAccountJpaRepository = userAccountJpaRepository;
		this.roleJpaRepository = roleJpaRepository;
		this.refreshTokenJpaRepository = refreshTokenJpaRepository;
		this.passwordResets = passwordResets;
		this.passwordEncoder = passwordEncoder;
	}

	@Override
	@Transactional
	public PasswordChangeResult changePassword(String username, String currentPassword, String newPassword) {
		UserAccountEntity account = userAccountJpaRepository.findByUsernameForUpdate(username)
			.orElse(null);
		if (account == null || !account.isEnabled() || account.isLocked()
			|| !passwordEncoder.matches(currentPassword, account.getPasswordHash())) {
			return PasswordChangeResult.CURRENT_PASSWORD_INVALID;
		}
		if (passwordEncoder.matches(newPassword, account.getPasswordHash())) {
			return PasswordChangeResult.NEW_PASSWORD_UNCHANGED;
		}
		replacePassword(account, newPassword);
		return PasswordChangeResult.UPDATED;
	}

	@Override
	@Transactional
	public boolean resetPassword(UUID userAccountId, String expectedUsername, String newPassword) {
		UserAccountEntity account = userAccountJpaRepository.findByIdForUpdate(userAccountId)
			.filter(item -> item.isEnabled() && !item.isLocked() && item.getUsername().equalsIgnoreCase(expectedUsername))
			.orElse(null);
		if (account == null) {
			return false;
		}
		replacePassword(account, newPassword);
		return true;
	}

	private void replacePassword(UserAccountEntity account, String newPassword) {
		account.changePasswordHash(passwordEncoder.encode(newPassword));
		Instant now = Instant.now();
		refreshTokenJpaRepository.revokeActiveByUserAccountId(account.getId(), now);
		passwordResets.consumeAll(account.getId(), now);
	}

	@Override
	@Transactional
	public UUID createGuardianAccount(String username, String rawPassword) {
		if (userAccountJpaRepository.findByUsernameIgnoreCase(username).isPresent()) {
			throw new DataIntegrityViolationException("A security account already exists for this username");
		}
		RoleEntity parentRole = roleJpaRepository.findByCode("PARENT")
			.filter(role -> role.isEnabled())
			.orElseThrow(() -> new IllegalStateException("Required security role is missing: PARENT"));
		UserAccountEntity account = new UserAccountEntity(
			username.strip().toLowerCase(Locale.ROOT), passwordEncoder.encode(rawPassword), Set.of(parentRole));
		// Écrit tout de suite : le numéro de connexion, inséré en JDBC, y fait référence.
		return userAccountJpaRepository.saveAndFlush(account).getId();
	}

	@Override
	@Transactional
	public void addGuardianRole(UUID userAccountId) {
		UserAccountEntity account = userAccountJpaRepository.findByIdForUpdate(userAccountId)
			.orElseThrow(() -> new IllegalStateException("Guardian security account was not found"));
		RoleEntity parentRole = roleJpaRepository.findByCode("PARENT")
			.filter(RoleEntity::isEnabled)
			.orElseThrow(() -> new IllegalStateException("Required security role is missing: PARENT"));
		if (!account.isEnabled()) {
			// Compte fermé à la fin d'un emploi : il rouvre pour le seul portail tuteur.
			account.updateEmployeeAccount(account.getUsername(), mergeRoles(account, Set.of(), Set.of()));
			account.enable();
		}
		account.addRole(parentRole);
	}

	@Override
	@Transactional
	public UUID createTechnicalAdminAccount(String username, String rawPassword) {
		if (userAccountJpaRepository.findByUsernameIgnoreCase(username).isPresent()) {
			throw new DataIntegrityViolationException("A security account already exists for this username");
		}
		// Écrit aussitôt : la fiche, gérée en SQL, référence ce compte dans la même transaction.
		return userAccountJpaRepository.saveAndFlush(new UserAccountEntity(username.strip().toLowerCase(Locale.ROOT),
			passwordEncoder.encode(rawPassword), Set.of(technicalAdminRole()))).getId();
	}

	@Override
	@Transactional
	public void revokeTechnicalAdminAccess(UUID userAccountId) {
		UserAccountEntity account = findTechnicalAdminAccount(userAccountId);
		Set<RoleEntity> remainingRoles = new LinkedHashSet<>(account.getRoles());
		remainingRoles.removeIf(role -> Role.TECHNICAL_ADMIN.equals(role.getCode()));
		if (remainingRoles.isEmpty()) {
			account.disable();
		} else {
			account.updateEmployeeAccount(account.getUsername(), remainingRoles);
		}
		refreshTokenJpaRepository.revokeActiveByUserAccountId(userAccountId, Instant.now());
	}

	@Override
	@Transactional
	public void restoreTechnicalAdminAccess(UUID userAccountId) {
		UserAccountEntity account = findTechnicalAdminAccount(userAccountId);
		account.addRole(technicalAdminRole());
		account.enable();
	}

	private UserAccountEntity findTechnicalAdminAccount(UUID userAccountId) {
		return userAccountJpaRepository.findByIdForUpdate(userAccountId)
			.orElseThrow(() -> new IllegalStateException("Technical administrator security account was not found"));
	}

	private RoleEntity technicalAdminRole() {
		return roleJpaRepository.findByCode(Role.TECHNICAL_ADMIN).filter(RoleEntity::isEnabled)
			.orElseThrow(() -> new IllegalStateException("Required security role is missing: " + Role.TECHNICAL_ADMIN));
	}

	@Override
	@Transactional
	public UUID createEmployeeAccount(String username, String rawPassword, Set<String> effectiveRoleCodes) {
		if (userAccountJpaRepository.findByUsernameIgnoreCase(username).isPresent()) {
			throw new DataIntegrityViolationException("A security account already exists for this username");
		}

		UserAccountEntity userAccount = new UserAccountEntity(
			username,
			passwordEncoder.encode(rawPassword),
			resolveEmployeeRoles(effectiveRoleCodes));
		return userAccountJpaRepository.save(userAccount).getId();
	}

	@Override
	@Transactional
	public void updateEmployeeAccount(UUID userAccountId, String username, Set<String> effectiveRoleCodes,
		Set<String> otherMembershipRoleCodes) {
		String normalizedUsername = username.strip().toLowerCase(Locale.ROOT);
		userAccountJpaRepository.findByUsernameIgnoreCase(normalizedUsername).ifPresent(existing -> {
			if (!existing.getId().equals(userAccountId)) {
				throw new DataIntegrityViolationException("A security account already exists for this username");
			}
		});
		UserAccountEntity userAccount = userAccountJpaRepository.findByIdForUpdate(userAccountId)
			.orElseThrow(() -> new IllegalStateException(EMPLOYEE_SECURITY_ACCOUNT_NOT_FOUND));
		userAccount.updateEmployeeAccount(normalizedUsername,
			mergeRoles(userAccount, resolveEmployeeRoles(effectiveRoleCodes), otherMembershipRoleCodes));
	}

	@Override
	@Transactional
	public void updateEmployeeRoles(UUID userAccountId, Set<String> effectiveRoleCodes,
		Set<String> otherMembershipRoleCodes) {
		UserAccountEntity userAccount = userAccountJpaRepository.findByIdForUpdate(userAccountId)
			.orElseThrow(() -> new IllegalStateException(EMPLOYEE_SECURITY_ACCOUNT_NOT_FOUND));
		userAccount.updateEmployeeAccount(userAccount.getUsername(),
			mergeRoles(userAccount, resolveEmployeeRoles(effectiveRoleCodes), otherMembershipRoleCodes));
	}

	@Override
	@Transactional
	public void addEmployeeRoles(UUID userAccountId, Set<String> roleCodes) {
		UserAccountEntity account = userAccountJpaRepository.findByIdForUpdate(userAccountId)
			.orElseThrow(() -> new IllegalStateException(EMPLOYEE_SECURITY_ACCOUNT_NOT_FOUND));
		resolveEmployeeRoles(roleCodes).forEach(account::addRole);
	}

	@Override
	@Transactional
	public void revokeEmployeeAccess(UUID userAccountId, Set<String> otherMembershipRoleCodes) {
		UserAccountEntity userAccount = findEmployeeAccount(userAccountId);
		Set<RoleEntity> remainingRoles = mergeRoles(userAccount, Set.of(), otherMembershipRoleCodes);
		if (remainingRoles.isEmpty()) {
			// Un compte conserve toujours au moins un rôle : la fermeture suffit à couper l'accès.
			userAccount.disable();
		} else {
			userAccount.updateEmployeeAccount(userAccount.getUsername(), remainingRoles);
		}
		refreshTokenJpaRepository.revokeActiveByUserAccountId(userAccountId, Instant.now());
	}

	@Override
	@Transactional
	public void restoreEmployeeAccess(UUID userAccountId, Set<String> effectiveRoleCodes,
		Set<String> otherMembershipRoleCodes) {
		UserAccountEntity userAccount = findEmployeeAccount(userAccountId);
		Set<RoleEntity> employmentRoles = resolveEmployeeRoles(effectiveRoleCodes);
		if (userAccount.isEnabled()) {
			// Un compte en service garde tous ses rôles, y compris ceux attribués hors d'un emploi.
			employmentRoles.forEach(userAccount::addRole);
			return;
		}
		// Un compte fermé peut porter les rôles d'un emploi terminé : ils ne doivent pas revenir.
		userAccount.updateEmployeeAccount(userAccount.getUsername(),
			mergeRoles(userAccount, employmentRoles, otherMembershipRoleCodes));
		userAccount.enable();
	}

	private UserAccountEntity findEmployeeAccount(UUID userAccountId) {
		return userAccountJpaRepository.findByIdForUpdate(userAccountId)
			.orElseThrow(() -> new IllegalStateException(EMPLOYEE_SECURITY_ACCOUNT_NOT_FOUND));
	}

	/**
	 * Ne crée aucun droit : seuls des rôles déjà portés par le compte peuvent être conservés. Un compte fermé ne retrouve
	 * pas son rôle plateforme en étant rouvert par une école.
	 */
	private Set<RoleEntity> mergeRoles(UserAccountEntity account, Set<RoleEntity> employmentRoles,
		Set<String> otherMembershipRoleCodes) {
		Set<RoleEntity> merged = new LinkedHashSet<>(employmentRoles);
		Set<String> platformRoleCodes = roleJpaRepository.findPlatformRoleCodes();
		account.getRoles().stream()
			.filter(role -> "PARENT".equals(role.getCode())
				|| account.isEnabled() && platformRoleCodes.contains(role.getCode())
				|| otherMembershipRoleCodes.contains(role.getCode()))
			.forEach(merged::add);
		return merged;
	}

	private Set<RoleEntity> resolveEmployeeRoles(Set<String> roleCodes) {
		if (roleCodes.isEmpty() || roleCodes.contains("ADMIN") || roleCodes.contains(Role.TECHNICAL_ADMIN)
			|| roleCodes.contains("PARENT")) {
			throw new IllegalArgumentException("Employee accounts cannot receive reserved platform or PARENT roles");
		}
		Set<RoleEntity> roles = new LinkedHashSet<>();
		for (String roleCode : roleCodes) {
			RoleEntity role = roleJpaRepository.findByCode(roleCode)
				.orElseThrow(() -> new IllegalStateException("Required security role is missing: " + roleCode));
			if (!role.isEnabled()) {
				throw new IllegalStateException("Required security role is disabled: " + roleCode);
			}
			roles.add(role);
		}
		return roles;
	}
}
