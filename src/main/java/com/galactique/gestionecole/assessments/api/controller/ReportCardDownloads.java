package com.galactique.gestionecole.assessments.api.controller;

import java.nio.charset.StandardCharsets;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import com.galactique.gestionecole.assessments.application.ReportCardService;

final class ReportCardDownloads {
	private ReportCardDownloads() { }

	static ResponseEntity<byte[]> response(ReportCardService.Pdf pdf) {
		return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).cacheControl(CacheControl.noStore())
			.header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(pdf.fileName(), StandardCharsets.UTF_8).build().toString())
			.body(pdf.content());
	}
}
