package com.galactique.gestionecole.documents.application;

import java.awt.image.BufferedImage;

/** Logo de l'école, null si elle n'en a pas, et QR code qui mène à la page de vérification. */
public record DocumentBranding(BufferedImage logo, BufferedImage qrCode) {
	public static final DocumentBranding NONE = new DocumentBranding(null, null);
}
