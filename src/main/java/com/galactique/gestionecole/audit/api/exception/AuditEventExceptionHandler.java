package com.galactique.gestionecole.audit.api.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.galactique.gestionecole.audit.application.InvalidAuditQueryException;

@RestControllerAdvice(basePackages = "com.galactique.gestionecole.audit.api")
public class AuditEventExceptionHandler {
	@ExceptionHandler(InvalidAuditQueryException.class)
	ResponseEntity<ProblemDetail> handleInvalidQuery(InvalidAuditQueryException exception) {
		return ResponseEntity.badRequest()
			.body(ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage()));
	}
}
