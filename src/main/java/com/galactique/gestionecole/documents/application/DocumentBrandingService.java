package com.galactique.gestionecole.documents.application;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;

import javax.imageio.ImageIO;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.qrcode.QRCodeWriter;

@Service
public class DocumentBrandingService {
	private static final int QR_SIZE = 300;

	private final DocumentVerificationService verifications;
	private final PictureService pictures;
	private final String clientUrl;

	public DocumentBrandingService(DocumentVerificationService verifications, PictureService pictures,
		@Value("${app.documents.client-url}") String clientUrl) {
		this.verifications = verifications;
		this.pictures = pictures;
		this.clientUrl = clientUrl.replaceAll("/+$", "");
	}

	@Transactional
	public DocumentBranding branding(UUID establishmentId, DocumentType type, UUID subjectId) {
		return new DocumentBranding(pictures.findLogo(establishmentId).map(DocumentBrandingService::decode).orElse(null),
			qrCode(clientUrl + "/verification/" + verifications.codeFor(establishmentId, type, subjectId)));
	}

	private static BufferedImage decode(PictureService.Picture picture) {
		try {
			return ImageIO.read(new ByteArrayInputStream(picture.content()));
		} catch (IOException exception) {
			return null;
		}
	}

	static BufferedImage qrCode(String text) {
		try {
			var matrix = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, QR_SIZE, QR_SIZE, Map.of(EncodeHintType.MARGIN, 1));
			var image = new BufferedImage(matrix.getWidth(), matrix.getHeight(), BufferedImage.TYPE_BYTE_BINARY);
			for (int y = 0; y < matrix.getHeight(); y++) {
				for (int x = 0; x < matrix.getWidth(); x++) {
					image.setRGB(x, y, matrix.get(x, y) ? 0x000000 : 0xFFFFFF);
				}
			}
			return image;
		} catch (WriterException exception) {
			throw new IllegalStateException("Unable to encode the verification link", exception);
		}
	}
}
