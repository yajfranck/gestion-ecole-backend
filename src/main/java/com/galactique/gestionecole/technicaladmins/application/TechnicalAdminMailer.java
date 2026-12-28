package com.galactique.gestionecole.technicaladmins.application;

public interface TechnicalAdminMailer {
	void sendInvitation(String email, String firstName, String token);
}
