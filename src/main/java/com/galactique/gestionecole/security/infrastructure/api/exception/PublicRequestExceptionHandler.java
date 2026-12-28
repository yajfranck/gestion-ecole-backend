package com.galactique.gestionecole.security.infrastructure.api.exception;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.galactique.gestionecole.security.infrastructure.security.TooManyPublicRequestsException;

@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class PublicRequestExceptionHandler {
	@ExceptionHandler(TooManyPublicRequestsException.class)
	ResponseEntity<ProblemDetail> handleTooManyRequests(TooManyPublicRequestsException exception) {
		return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
			.header(HttpHeaders.RETRY_AFTER, String.valueOf(exception.retryAfter().toSeconds() + 1))
			.body(ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS, "Too many requests; try again later"));
	}
}
