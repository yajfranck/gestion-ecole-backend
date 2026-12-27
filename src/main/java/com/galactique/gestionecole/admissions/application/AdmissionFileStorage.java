package com.galactique.gestionecole.admissions.application;

import java.io.IOException;
import java.io.InputStream;

public interface AdmissionFileStorage {
	record StoredFile(String storageKey, String fileName, String mediaType, long size) { }

	/** Accepte un PDF ou une image dont le contenu correspond au type annoncé. */
	StoredFile store(byte[] bytes, String fileName, String mediaType);

	InputStream open(String storageKey) throws IOException;

	void delete(String storageKey);
}
