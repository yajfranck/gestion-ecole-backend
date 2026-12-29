package com.galactique.gestionecole.documents.api.controller;

import java.io.IOException;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.documents.application.PictureService;

@RestController
@RequestMapping("/api/v1/establishments/{establishmentId}")
public class PictureController {
	private final PictureService pictures;

	public PictureController(PictureService pictures) {
		this.pictures = pictures;
	}

	/** Retourne le logo de l’établissement. */
	@GetMapping("/logo")
	@PreAuthorize("hasAuthority('can_establishment_read')")
	public ResponseEntity<byte[]> getLogo(@PathVariable UUID establishmentId, Authentication authentication) {
		return image(pictures.findLogo(establishmentId, authentication.getName()));
	}

	/** Enregistre le logo imprimé sur les documents, à la place du précédent. */
	@PutMapping(value = "/logo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@PreAuthorize("hasAuthority('can_establishment_update')")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void saveLogo(@PathVariable UUID establishmentId, @RequestPart("file") MultipartFile file,
		Authentication authentication) throws IOException {
		pictures.saveLogo(establishmentId, file.getBytes(), file.getContentType(), authentication.getName());
	}

	/** Retire le logo de l’établissement. */
	@DeleteMapping("/logo")
	@PreAuthorize("hasAuthority('can_establishment_update')")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void deleteLogo(@PathVariable UUID establishmentId, Authentication authentication) {
		pictures.deleteLogo(establishmentId, authentication.getName());
	}

	/** Retourne la photo d’identité d’un élève. */
	@GetMapping("/students/{studentId}/photo")
	@PreAuthorize("hasAuthority('can_student_read')")
	public ResponseEntity<byte[]> getStudentPhoto(@PathVariable UUID establishmentId, @PathVariable UUID studentId,
		Authentication authentication) {
		return image(pictures.findPhoto(establishmentId, studentId, new EmployeeActor(authentication.getName())));
	}

	/** Enregistre la photo d’identité d’un élève, à la place de la précédente. */
	@PutMapping(value = "/students/{studentId}/photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@PreAuthorize("hasAuthority('can_student_update')")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void saveStudentPhoto(@PathVariable UUID establishmentId, @PathVariable UUID studentId,
		@RequestPart("file") MultipartFile file, Authentication authentication) throws IOException {
		pictures.savePhoto(establishmentId, studentId, file.getBytes(), file.getContentType(),
			new EmployeeActor(authentication.getName()));
	}

	/** Retire la photo d’identité d’un élève. */
	@DeleteMapping("/students/{studentId}/photo")
	@PreAuthorize("hasAuthority('can_student_update')")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void deleteStudentPhoto(@PathVariable UUID establishmentId, @PathVariable UUID studentId, Authentication authentication) {
		pictures.deletePhoto(establishmentId, studentId, new EmployeeActor(authentication.getName()));
	}

	private static ResponseEntity<byte[]> image(PictureService.Picture picture) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType(picture.mediaType()))
			.body(picture.content());
	}
}
