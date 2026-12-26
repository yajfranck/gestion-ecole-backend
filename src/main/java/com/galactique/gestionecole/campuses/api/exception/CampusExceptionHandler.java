package com.galactique.gestionecole.campuses.api.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.galactique.gestionecole.campuses.application.CampusAccessDeniedException;
import com.galactique.gestionecole.campuses.application.CampusConflictException;
import com.galactique.gestionecole.campuses.application.CampusNotFoundException;

@RestControllerAdvice(basePackages = "com.galactique.gestionecole.campuses.api")
public class CampusExceptionHandler {
	@ExceptionHandler(CampusNotFoundException.class)
	ResponseEntity<ProblemDetail> handleNotFound() {
		return problem(HttpStatus.NOT_FOUND, "Campus, academic year or establishment not found");
	}

	@ExceptionHandler(CampusAccessDeniedException.class)
	ResponseEntity<ProblemDetail> handleAccessDenied() {
		return problem(HttpStatus.FORBIDDEN, "MULTI_CAMPUS entitlement and establishment access are required");
	}

	@ExceptionHandler(CampusConflictException.class)
	ResponseEntity<ProblemDetail> handleConflict(CampusConflictException exception) {
		return problem(HttpStatus.CONFLICT, exception.getMessage());
	}

	private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String detail) {
		return ResponseEntity.status(status).body(ProblemDetail.forStatusAndDetail(status, detail));
	}
}
