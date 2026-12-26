package com.galactique.gestionecole.communication.api.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.galactique.gestionecole.communication.application.CommunicationConflictException;
import com.galactique.gestionecole.communication.application.CommunicationNotFoundException;
import com.galactique.gestionecole.communication.application.CommunicationValidationException;

@RestControllerAdvice(basePackages = "com.galactique.gestionecole.communication.api")
public class CommunicationExceptionHandler {
	@ExceptionHandler(CommunicationNotFoundException.class)
	ResponseEntity<ProblemDetail> handleNotFound() {
		return problem(HttpStatus.NOT_FOUND, "Announcement, conversation, recipient, class or academic year not found");
	}

	@ExceptionHandler(CommunicationValidationException.class)
	ResponseEntity<ProblemDetail> handleValidation(CommunicationValidationException exception) {
		return problem(HttpStatus.BAD_REQUEST, exception.getMessage());
	}

	/** Traité ici car le gestionnaire par défaut journalise l'erreur de lecture, qui peut citer le message saisi. */
	@ExceptionHandler(HttpMessageNotReadableException.class)
	ResponseEntity<ProblemDetail> handleUnreadableBody() {
		return problem(HttpStatus.BAD_REQUEST, "The request body is missing or invalid");
	}

	@ExceptionHandler(CommunicationConflictException.class)
	ResponseEntity<ProblemDetail> handleConflict(CommunicationConflictException exception) {
		ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
		body.setProperty("code", exception.code());
		return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
	}

	private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String detail) {
		return ResponseEntity.status(status).body(ProblemDetail.forStatusAndDetail(status, detail));
	}
}
