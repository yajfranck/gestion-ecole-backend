package com.galactique.gestionecole.documents.api.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.galactique.gestionecole.documents.api.dto.DocumentVerificationResponse;
import com.galactique.gestionecole.documents.application.DocumentVerificationService;

@RestController
@RequestMapping("/api/v1/document-verifications")
public class DocumentVerificationController {
	private final DocumentVerificationService verifications;

	public DocumentVerificationController(DocumentVerificationService verifications) {
		this.verifications = verifications;
	}

	/** Route publique : compare un reçu ou un certificat imprimé aux données actuelles de l’école. */
	@GetMapping("/{code}")
	public ResponseEntity<DocumentVerificationResponse> verifyDocument(@PathVariable String code) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(DocumentVerificationResponse.from(verifications.verify(code)));
	}
}
