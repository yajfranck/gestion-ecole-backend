package com.galactique.gestionecole.onlinepayments.api;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.galactique.gestionecole.guardians.application.GuardianNotFoundException;
import com.galactique.gestionecole.onlinepayments.application.OnlinePaymentException;
import com.galactique.gestionecole.tuition.application.TuitionNotFoundException;

@RestControllerAdvice(basePackages = "com.galactique.gestionecole.onlinepayments.api")
public class OnlinePaymentExceptionHandler {
	@ExceptionHandler(OnlinePaymentException.class)
	ProblemDetail handleRefusal(OnlinePaymentException exception) {
		return problem(switch (exception.reason()) {
			case INVALID_AMOUNT, INVALID_PHONE, INVALID_KEY, TEST_KEY_REFUSED -> HttpStatus.BAD_REQUEST;
			case PROVIDER_UNAVAILABLE, ENCRYPTION_NOT_CONFIGURED -> HttpStatus.SERVICE_UNAVAILABLE;
			default -> HttpStatus.CONFLICT;
		}, exception.getMessage(), exception.reason().name());
	}

	@ExceptionHandler({TuitionNotFoundException.class, GuardianNotFoundException.class})
	ProblemDetail handleNotFound() { return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Frais ou paiement introuvable."); }

	private static ProblemDetail problem(HttpStatus status, String detail, String code) {
		var problem = ProblemDetail.forStatusAndDetail(status, detail);
		problem.setProperty("code", code);
		return problem;
	}
}
