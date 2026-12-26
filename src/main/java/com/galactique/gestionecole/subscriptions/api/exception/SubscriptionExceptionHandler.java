package com.galactique.gestionecole.subscriptions.api.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.galactique.gestionecole.establishments.application.EstablishmentNotFoundException;
import com.galactique.gestionecole.licenses.application.LicenseConflictException;
import com.galactique.gestionecole.subscriptions.application.SubscriptionConflictException;
import com.galactique.gestionecole.subscriptions.application.SubscriptionNotFoundException;
import com.galactique.gestionecole.subscriptions.application.SubscriptionValidationException;

@RestControllerAdvice(basePackages = "com.galactique.gestionecole.subscriptions.api")
public class SubscriptionExceptionHandler {
	@ExceptionHandler({SubscriptionNotFoundException.class, EstablishmentNotFoundException.class})
	ResponseEntity<ProblemDetail> handleNotFound() {
		return problem(HttpStatus.NOT_FOUND, null, "Subscription, invoice, payment, offer or establishment not found");
	}

	@ExceptionHandler(SubscriptionValidationException.class)
	ResponseEntity<ProblemDetail> handleValidation(SubscriptionValidationException exception) {
		return problem(HttpStatus.BAD_REQUEST, null, exception.getMessage());
	}

	@ExceptionHandler(SubscriptionConflictException.class)
	ResponseEntity<ProblemDetail> handleConflict(SubscriptionConflictException exception) {
		return problem(HttpStatus.CONFLICT, exception.code(), exception.getMessage());
	}

	@ExceptionHandler(LicenseConflictException.class)
	ResponseEntity<ProblemDetail> handleLicenseConflict() {
		return problem(HttpStatus.CONFLICT, "SUBSCRIPTION_LICENSE_CONFLICT",
			"The establishment license cannot follow the subscription in its current state");
	}

	private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String code, String detail) {
		ProblemDetail body = ProblemDetail.forStatusAndDetail(status, detail);
		if (code != null) {
			body.setProperty("code", code);
		}
		return ResponseEntity.status(status).body(body);
	}
}
