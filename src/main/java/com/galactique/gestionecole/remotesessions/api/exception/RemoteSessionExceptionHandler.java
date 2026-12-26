package com.galactique.gestionecole.remotesessions.api.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.galactique.gestionecole.remotesessions.application.RemoteSessionConflictException;
import com.galactique.gestionecole.remotesessions.application.RemoteSessionNotFoundException;
import com.galactique.gestionecole.remotesessions.application.RemoteSessionValidationException;

@RestControllerAdvice(basePackages = "com.galactique.gestionecole.remotesessions.api")
public class RemoteSessionExceptionHandler {
	@ExceptionHandler(RemoteSessionNotFoundException.class)
	ResponseEntity<ProblemDetail> handleNotFound() {
		return problem(HttpStatus.NOT_FOUND, "Remote session, class, student or academic year not found");
	}

	@ExceptionHandler(RemoteSessionValidationException.class)
	ResponseEntity<ProblemDetail> handleValidation(RemoteSessionValidationException exception) {
		return problem(HttpStatus.BAD_REQUEST, exception.getMessage());
	}

	@ExceptionHandler(RemoteSessionConflictException.class)
	ResponseEntity<ProblemDetail> handleConflict(RemoteSessionConflictException exception) {
		ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
		body.setProperty("code", exception.code());
		return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
	}

	private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String detail) {
		return ResponseEntity.status(status).body(ProblemDetail.forStatusAndDetail(status, detail));
	}
}
