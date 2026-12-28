package com.galactique.gestionecole.security.application;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.security.domain.PasswordChangeResult;
import com.galactique.gestionecole.security.domain.SecurityAccountProvisioner;

@Service
public class PasswordChangeApplicationService {
	private final SecurityAccountProvisioner securityAccountProvisioner;

	public PasswordChangeApplicationService(SecurityAccountProvisioner securityAccountProvisioner) {
		this.securityAccountProvisioner = securityAccountProvisioner;
	}

	@Transactional
	public void changePassword(String username, String currentPassword, String newPassword) {
		if (currentPassword == null || currentPassword.isBlank()) {
			throw new IncorrectCurrentPasswordException();
		}
		PasswordPolicy.require(newPassword);

		PasswordChangeResult result = securityAccountProvisioner.changePassword(
			username, currentPassword, newPassword);
		if (result == PasswordChangeResult.CURRENT_PASSWORD_INVALID) {
			throw new IncorrectCurrentPasswordException();
		}
		if (result == PasswordChangeResult.NEW_PASSWORD_UNCHANGED) {
			throw new InvalidNewPasswordException("New password must be different from the current password");
		}
	}
}