package com.galactique.gestionecole.documents.api.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.galactique.gestionecole.documents.application.DocumentNotFoundException;
import com.galactique.gestionecole.shared.files.InvalidDocumentException;
import com.galactique.gestionecole.students.application.StudentAccessDeniedException;
import com.galactique.gestionecole.students.application.StudentNotFoundException;

@RestControllerAdvice(basePackages = "com.galactique.gestionecole.documents.api.controller")
public class DocumentExceptionHandler {
	@ExceptionHandler({DocumentNotFoundException.class, StudentNotFoundException.class})
	ResponseEntity<ProblemDetail> handleNotFound() {
		return problem(HttpStatus.NOT_FOUND, "Document, picture or student not found");
	}

	@ExceptionHandler(StudentAccessDeniedException.class)
	ResponseEntity<ProblemDetail> handleAccessDenied() {
		return problem(HttpStatus.FORBIDDEN, "Operation is outside the caller's establishment scope");
	}

	@ExceptionHandler(InvalidDocumentException.class)
	ResponseEntity<ProblemDetail> handleInvalidPicture() {
		var detail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "The picture must be a valid PNG or JPEG image");
		detail.setProperty("code", "INVALID_PICTURE");
		return ResponseEntity.badRequest().body(detail);
	}

	private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String detail) {
		return ResponseEntity.status(status).body(ProblemDetail.forStatusAndDetail(status, detail));
	}
}
