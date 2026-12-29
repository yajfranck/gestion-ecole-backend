package com.galactique.gestionecole.documents.application;

import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import javax.imageio.ImageIO;

import com.galactique.gestionecole.shared.files.DocumentSignature;
import com.galactique.gestionecole.shared.files.InvalidDocumentException;

/** Réduit et réencode l'image reçue : les métadonnées, dont la position GPS d'une photo, ne sont pas conservées. */
final class PictureNormalizer {
	private static final int MAX_SIDE = 600;
	/** Refuse, avant de la décoder, une image dont la taille épuiserait la mémoire. */
	private static final long MAX_PIXELS = 40_000_000;

	private PictureNormalizer() { }

	static byte[] normalize(byte[] bytes, String mediaType, String format) {
		if (!"image/png".equals(mediaType) && !"image/jpeg".equals(mediaType) || !DocumentSignature.matches(bytes, mediaType)) {
			throw new InvalidDocumentException();
		}
		try {
			BufferedImage source = read(bytes);
			double ratio = Math.min(1, (double) MAX_SIDE / Math.max(source.getWidth(), source.getHeight()));
			int width = Math.max(1, (int) Math.round(source.getWidth() * ratio));
			int height = Math.max(1, (int) Math.round(source.getHeight() * ratio));
			boolean opaque = "jpg".equals(format);
			var target = new BufferedImage(width, height, opaque ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB);
			var graphics = target.createGraphics();
			graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
			if (opaque) {
				graphics.setColor(Color.WHITE);
				graphics.fillRect(0, 0, width, height);
			}
			graphics.drawImage(source, 0, 0, width, height, null);
			graphics.dispose();
			var output = new ByteArrayOutputStream();
			ImageIO.write(target, format, output);
			return output.toByteArray();
		} catch (IOException | RuntimeException exception) {
			throw new InvalidDocumentException();
		}
	}

	private static BufferedImage read(byte[] bytes) throws IOException {
		try (var input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
			var readers = ImageIO.getImageReaders(input);
			if (!readers.hasNext()) {
				throw new InvalidDocumentException();
			}
			var reader = readers.next();
			try {
				reader.setInput(input, true, true);
				if ((long) reader.getWidth(0) * reader.getHeight(0) > MAX_PIXELS) {
					throw new InvalidDocumentException();
				}
				return reader.read(0);
			} finally {
				reader.dispose();
			}
		}
	}
}
