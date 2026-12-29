package com.galactique.gestionecole.shared.files;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.galactique.gestionecole.learning.application.LearningContentValidationException;
import com.galactique.gestionecole.learning.infrastructure.storage.FileSystemLearningFileStorage;

/**
 * Pièces privées (justificatifs, photos, logos), un sous-dossier par usage dans le volume existant.
 * Le nettoyage des supports de cours ne parcourt pas ces sous-dossiers. Un fichier suit la transaction :
 * il ne reste pas après une annulation et ne disparaît qu'après la validation.
 */
@Component
public class PrivateDocumentStorage {
	public enum Folder {
		ABSENCES("absences"), STUDENT_PHOTOS("student-photos"), LOGOS("logos");

		private final String path;

		Folder(String path) { this.path = path; }
	}

	public record StoredDocument(String storageKey, String fileName, String mediaType, long size) { }

	private static final Logger logger = LoggerFactory.getLogger(PrivateDocumentStorage.class);

	private final Path root;
	private final long maxBytes;

	public PrivateDocumentStorage(@Value("${app.learning.storage-root}") String root,
		@Value("${app.learning.max-file-size-bytes}") long maxBytes) {
		this.root = Path.of(root);
		this.maxBytes = maxBytes;
	}

	/** À appeler dans une transaction. */
	public StoredDocument store(Folder folder, byte[] bytes, String fileName, String mediaType) {
		if (!DocumentSignature.matches(bytes, mediaType)) {
			throw new InvalidDocumentException();
		}
		try {
			var stored = files(folder).store(bytes, fileName, mediaType, maxBytes);
			deleteAfter(folder, stored.storageKey(), TransactionSynchronization.STATUS_ROLLED_BACK);
			return new StoredDocument(stored.storageKey(), stored.fileName(), stored.mediaType(), stored.size());
		} catch (LearningContentValidationException exception) {
			throw new InvalidDocumentException();
		}
	}

	public InputStream open(Folder folder, String storageKey) throws IOException {
		return files(folder).open(storageKey);
	}

	/** À appeler dans une transaction. */
	public void deleteOnCommit(Folder folder, String storageKey) {
		deleteAfter(folder, storageKey, TransactionSynchronization.STATUS_COMMITTED);
	}

	private FileSystemLearningFileStorage files(Folder folder) {
		return new FileSystemLearningFileStorage(root.resolve(folder.path).toString());
	}

	private void deleteAfter(Folder folder, String storageKey, int expectedStatus) {
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override
			public void afterCompletion(int status) {
				if (status != expectedStatus) {
					return;
				}
				try {
					files(folder).delete(storageKey);
				} catch (RuntimeException exception) {
					logger.warn("Private document file could not be deleted", exception);
				}
			}
		});
	}
}
