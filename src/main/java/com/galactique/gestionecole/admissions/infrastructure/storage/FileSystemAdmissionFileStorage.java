package com.galactique.gestionecole.admissions.infrastructure.storage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.galactique.gestionecole.admissions.application.AdmissionException;
import com.galactique.gestionecole.admissions.application.AdmissionException.Reason;
import com.galactique.gestionecole.admissions.application.AdmissionFileStorage;
import com.galactique.gestionecole.learning.application.LearningContentValidationException;
import com.galactique.gestionecole.learning.infrastructure.storage.FileSystemLearningFileStorage;

/** Pièces des dossiers, dans un sous-dossier privé que le nettoyage des supports de cours ne parcourt pas. */
@Component
public class FileSystemAdmissionFileStorage implements AdmissionFileStorage {
	private final FileSystemLearningFileStorage files;
	private final long maxBytes;

	public FileSystemAdmissionFileStorage(@Value("${app.admissions.storage-root}") String root,
		@Value("${app.admissions.max-file-size-bytes}") long maxBytes) {
		this.files = new FileSystemLearningFileStorage(Path.of(root).toString());
		this.maxBytes = maxBytes;
	}

	@Override
	public StoredFile store(byte[] bytes, String fileName, String mediaType) {
		if (bytes == null || !matches(bytes, mediaType)) {
			throw invalid();
		}
		try {
			var stored = files.store(bytes, fileName, mediaType, maxBytes);
			return new StoredFile(stored.storageKey(), stored.fileName(), stored.mediaType(), stored.size());
		} catch (LearningContentValidationException exception) {
			throw invalid();
		}
	}

	@Override
	public InputStream open(String storageKey) throws IOException {
		return files.open(storageKey);
	}

	@Override
	public void delete(String storageKey) {
		files.delete(storageKey);
	}

	private static AdmissionException invalid() {
		return new AdmissionException(Reason.INVALID_DOCUMENT, "The file must be a valid PDF, PNG, JPEG or WebP within the size limit");
	}

	private static boolean matches(byte[] bytes, String mediaType) {
		return switch (mediaType == null ? "" : mediaType.strip().toLowerCase(java.util.Locale.ROOT)) {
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
