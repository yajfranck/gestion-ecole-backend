package com.galactique.gestionecole.admissions.api.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.mail.MailException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.galactique.gestionecole.admissions.api.controller.SchoolAdmissionController;
import com.galactique.gestionecole.admissions.application.AdmissionAccessDeniedException;
import com.galactique.gestionecole.admissions.application.AdmissionException;
import com.galactique.gestionecole.admissions.application.AdmissionNotFoundException;
import com.galactique.gestionecole.admissions.application.InvalidParentRegistrationException;
import com.galactique.gestionecole.admissions.application.TooManyRegistrationsException;

@RestControllerAdvice(basePackageClasses = SchoolAdmissionController.class)
public class AdmissionExceptionHandler {
	@ExceptionHandler(AdmissionException.class)
	public ProblemDetail refused(AdmissionException exception) {
		var problem = problem(exception.reason().conflict() ? HttpStatus.CONFLICT : HttpStatus.BAD_REQUEST, exception.getMessage());
		problem.setProperty("code", exception.reason().name());
		return problem;
	}

	@ExceptionHandler(AdmissionNotFoundException.class)
	public ProblemDetail notFound() {
		return problem(HttpStatus.NOT_FOUND, "Admission request, document or school was not found");
	}

	@ExceptionHandler(AdmissionAccessDeniedException.class)
	public ProblemDetail denied() {
		return problem(HttpStatus.FORBIDDEN, "Admissions are not available for this account or school");
	}

	@ExceptionHandler(InvalidParentRegistrationException.class)
	public ProblemDetail invalidRegistration() {
		return problem(HttpStatus.UNAUTHORIZED, "The link is invalid, expired or already used");
	}

	@ExceptionHandler(TooManyRegistrationsException.class)
	public ProblemDetail tooManyRegistrations() {
		return problem(HttpStatus.TOO_MANY_REQUESTS, "Too many registrations; try again later");
	}

	/** L'opération est annulée : elle peut être relancée sans doublon. */
	@ExceptionHandler(MailException.class)
	public ProblemDetail mailFailure() {
		return problem(HttpStatus.SERVICE_UNAVAILABLE, "The email could not be sent; nothing was changed");
	}

	private static ProblemDetail problem(HttpStatus status, String detail) {
		return ProblemDetail.forStatusAndDetail(status, detail);
	}
}
