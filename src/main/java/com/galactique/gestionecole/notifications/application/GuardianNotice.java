package com.galactique.gestionecole.notifications.application;

import java.util.UUID;

/**
 * Événement à annoncer aux tuteurs d'un élève. {@code {eleve}} est remplacé par son prénom dans le texte.
 * {@code onlyGuardianId} null vise tous les tuteurs. {@code key} identifie l'événement : publié deux fois, il n'est annoncé qu'une fois.
 */
public record GuardianNotice(UUID establishmentId, UUID studentId, Kind kind, String text, String key, UUID onlyGuardianId) {
	public GuardianNotice(UUID establishmentId, UUID studentId, Kind kind, String text, String key) {
		this(establishmentId, studentId, kind, text, key, null);
	}

	public enum Kind { ABSENCE, PAYMENT_REMINDER, REPORT_CARD, PHONE_ACCESS }
}
