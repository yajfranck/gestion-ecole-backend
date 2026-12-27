package com.galactique.gestionecole.admissions.application;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.galactique.gestionecole.admissions.domain.AdmissionDocument;
import com.galactique.gestionecole.admissions.domain.AdmissionRepository;

/** Garde les fichiers et la base cohérents : un fichier ne disparaît qu'après la validation, et ne reste pas après une annulation. */
@Component
class AdmissionFiles {
	private static final Logger logger = LoggerFactory.getLogger(AdmissionFiles.class);

	private final AdmissionFileStorage storage;
	private final AdmissionRepository admissions;

	AdmissionFiles(AdmissionFileStorage storage, AdmissionRepository admissions) {
		this.storage = storage;
		this.admissions = admissions;
	}

	AdmissionFileStorage.StoredFile store(byte[] bytes, String fileName, String mediaType) {
		var stored = storage.store(bytes, fileName, mediaType);
		deleteAfter(stored.storageKey(), TransactionSynchronization.STATUS_ROLLED_BACK);
		return stored;
	}

	void remove(List<AdmissionDocument> documents) {
		for (var document : documents) {
			admissions.deleteDocument(document.id());
			deleteAfter(document.storageKey(), TransactionSynchronization.STATUS_COMMITTED);
		}
	}

	AdmissionDownload open(UUID requestId, UUID documentId) {
		var document = admissions.findDocuments(requestId).stream().filter(item -> item.id().equals(documentId)).findFirst()
			.orElseThrow(AdmissionNotFoundException::new);
		try {
			return new AdmissionDownload(document, storage.open(document.storageKey()));
		} catch (IOException exception) {
			throw new AdmissionNotFoundException();
		}
	}

	private void deleteAfter(String storageKey, int expectedStatus) {
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override
			public void afterCompletion(int status) {
				if (status != expectedStatus) {
					return;
				}
				try {
					storage.delete(storageKey);
				} catch (RuntimeException exception) {
					logger.warn("Admission document file could not be deleted", exception);
				}
			}
		});
	}
}
