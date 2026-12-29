package com.galactique.gestionecole.shared.files;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;

/** Compare le début d'un fichier au type annoncé, pour refuser un fichier renommé. */
public final class DocumentSignature {
	private DocumentSignature() { }

	/** Vrai pour un PDF ou une image PNG, JPEG ou WebP dont le contenu correspond au type. */
	public static boolean matches(byte[] bytes, String mediaType) {
		return bytes != null && switch (mediaType == null ? "" : mediaType.strip().toLowerCase(Locale.ROOT)) {
			case "application/pdf" -> startsWith(bytes, 0, "%PDF-".getBytes(StandardCharsets.US_ASCII));
			case "image/png" -> startsWith(bytes, 0, new byte[] {(byte) 0x89, 'P', 'N', 'G'});
			case "image/jpeg" -> startsWith(bytes, 0, new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF});
			case "image/webp" -> startsWith(bytes, 0, new byte[] {'R', 'I', 'F', 'F'}) && startsWith(bytes, 8, new byte[] {'W', 'E', 'B', 'P'});
			default -> false;
		};
	}

	private static boolean startsWith(byte[] bytes, int offset, byte[] signature) {
		return bytes.length >= offset + signature.length
			&& Arrays.equals(bytes, offset, offset + signature.length, signature, 0, signature.length);
	}
}
