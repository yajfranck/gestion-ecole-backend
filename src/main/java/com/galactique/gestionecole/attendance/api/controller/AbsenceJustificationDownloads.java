package com.galactique.gestionecole.attendance.api.controller;

import java.nio.charset.StandardCharsets;

import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import com.galactique.gestionecole.attendance.application.AbsenceJustificationService;

final class AbsenceJustificationDownloads {
	private AbsenceJustificationDownloads() { }

	/** Toujours en pièce jointe : ouvrir l'adresse n'affiche jamais un fichier reçu d'un tiers. */
	static ResponseEntity<InputStreamResource> response(AbsenceJustificationService.Download download) {
		var document = download.document();
		return ResponseEntity.ok().contentType(MediaType.parseMediaType(document.mediaType())).cacheControl(CacheControl.noStore())
			.header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
				.filename(document.fileName(), StandardCharsets.UTF_8).build().toString())
			.contentLength(document.size()).body(new InputStreamResource(download.stream()));
	}
}
