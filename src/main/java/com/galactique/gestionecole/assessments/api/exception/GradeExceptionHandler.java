package com.galactique.gestionecole.assessments.api.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.galactique.gestionecole.assessments.application.GradeException;
import com.galactique.gestionecole.assessments.application.GradeException.Reason;
import com.galactique.gestionecole.assessments.application.GradeNotFoundException;
import com.galactique.gestionecole.guardians.application.GuardianAccessDeniedException;
import com.galactique.gestionecole.guardians.application.GuardianNotFoundException;

@RestControllerAdvice(basePackages = "com.galactique.gestionecole.assessments.api.controller")
public class GradeExceptionHandler {
	@ExceptionHandler({GradeNotFoundException.class, GuardianNotFoundException.class})
	ResponseEntity<ProblemDetail> handleNotFound() {
		return problem(HttpStatus.NOT_FOUND, "Class, assessment, period or report card not found", null);
	}

	@ExceptionHandler(GuardianAccessDeniedException.class)
	ResponseEntity<ProblemDetail> handleAccessDenied() {
		return problem(HttpStatus.FORBIDDEN, "Access is outside the caller's scope", null);
	}

	@ExceptionHandler(GradeException.class)
	ResponseEntity<ProblemDetail> handleRefusal(GradeException exception) {
		var status = exception.reason() == Reason.NOT_YOUR_SUBJECT ? HttpStatus.FORBIDDEN
			: exception.reason().conflict() ? HttpStatus.CONFLICT : HttpStatus.BAD_REQUEST;
		return problem(status, exception.getMessage(), exception.reason().name());
	}

	private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String message, String code) {
		var detail = ProblemDetail.forStatusAndDetail(status, message);
		if (code != null) {
			detail.setProperty("code", code);
		}
		return ResponseEntity.status(status).body(detail);
	}
}
