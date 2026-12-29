package com.galactique.gestionecole.admissions.infrastructure.storage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.galactique.gestionecole.admissions.application.AdmissionException;
import com.galactique.gestionecole.admissions.application.AdmissionException.Reason;
import com.galactique.gestionecole.admissions.application.AdmissionFileStorage;
import com.galactique.gestionecole.learning.application.LearningContentValidationException;
import com.galactique.gestionecole.learning.infrastructure.storage.FileSystemLearningFileStorage;
import com.galactique.gestionecole.shared.files.DocumentSignature;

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
		if (!DocumentSignature.matches(bytes, mediaType)) {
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
}
