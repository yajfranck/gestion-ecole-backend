package com.galactique.gestionecole.security.infrastructure.api.exception;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.galactique.gestionecole.security.application.PhoneAccessException;

@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class PhoneAccessExceptionHandler {
	@ExceptionHandler(PhoneAccessException.class)
	ProblemDetail handle(PhoneAccessException exception) {
		var status = switch (exception.reason()) {
			case INVALID_PHONE, INVALID_CODE -> HttpStatus.BAD_REQUEST;
			case TOO_MANY_CODES -> HttpStatus.TOO_MANY_REQUESTS;
			case PHONE_IN_USE, NOT_A_PARENT_ACCOUNT, PHONE_IS_ONLY_ACCESS -> HttpStatus.CONFLICT;
			case PHONE_LOGIN_UNAVAILABLE, SMS_NOT_SENT -> HttpStatus.SERVICE_UNAVAILABLE;
		};
		var detail = ProblemDetail.forStatusAndDetail(status, "Phone access refused");
		detail.setProperty("code", exception.reason().name());
		return detail;
	}
}
