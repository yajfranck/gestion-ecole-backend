package com.galactique.gestionecole.admissions.api.controller;

import java.nio.charset.StandardCharsets;

import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import com.galactique.gestionecole.admissions.application.AdmissionDownload;

final class AdmissionDownloads {
	private AdmissionDownloads() { }

	/** Toujours en pièce jointe : un fichier reçu d'un tiers n'est jamais affiché par l'application. */
	static ResponseEntity<InputStreamResource> response(AdmissionDownload download) {
		var document = download.document();
		return ResponseEntity.ok().contentType(MediaType.parseMediaType(document.mediaType())).cacheControl(CacheControl.noStore())
			.header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
				.filename(document.fileName(), StandardCharsets.UTF_8).build().toString())
			.contentLength(document.size()).body(new InputStreamResource(download.stream()));
	}
}
