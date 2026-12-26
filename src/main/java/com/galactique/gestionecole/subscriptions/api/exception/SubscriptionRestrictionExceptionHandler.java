package com.galactique.gestionecole.subscriptions.api.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.galactique.gestionecole.subscriptions.application.SubscriptionQuotaExceededException;
import com.galactique.gestionecole.subscriptions.application.SubscriptionReadOnlyException;

/** Volontairement commun à tous les modules : lecture seule et quotas peuvent refuser n'importe quelle écriture. */
@RestControllerAdvice
public class SubscriptionRestrictionExceptionHandler {
	@ExceptionHandler(SubscriptionReadOnlyException.class)
	ResponseEntity<ProblemDetail> handleReadOnly() {
		ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN,
			"The establishment subscription only allows reading and exporting data");
		body.setProperty("code", SubscriptionReadOnlyException.CODE);
		return ResponseEntity.status(HttpStatus.FORBIDDEN).body(body);
	}

	@ExceptionHandler(SubscriptionQuotaExceededException.class)
	ResponseEntity<ProblemDetail> handleQuota(SubscriptionQuotaExceededException exception) {
		ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
		body.setProperty("code", SubscriptionQuotaExceededException.CODE);
		body.setProperty("resource", exception.resource().name());
		body.setProperty("limit", exception.limit());
		body.setProperty("used", exception.used());
		return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
	}
}
