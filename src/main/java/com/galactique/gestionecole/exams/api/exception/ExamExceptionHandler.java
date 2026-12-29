package com.galactique.gestionecole.exams.api.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.galactique.gestionecole.exams.application.ExamException;
import com.galactique.gestionecole.exams.application.ExamException.Reason;
import com.galactique.gestionecole.exams.application.ExamNotFoundException;
import com.galactique.gestionecole.guardians.application.GuardianAccessDeniedException;
import com.galactique.gestionecole.guardians.application.GuardianNotFoundException;

@RestControllerAdvice(basePackages = "com.galactique.gestionecole.exams.api.controller")
public class ExamExceptionHandler {
	@ExceptionHandler(GuardianNotFoundException.class)
	ProblemDetail handleChildNotFound() {
		return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Child or enrollment not found");
	}

	@ExceptionHandler(GuardianAccessDeniedException.class)
	ProblemDetail handleAccessDenied() {
		return ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, "Access is outside the caller's scope");
	}

	@ExceptionHandler(ExamNotFoundException.class)
	ProblemDetail handleNotFound(ExamNotFoundException exception) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, exception.getMessage());
	}

	@ExceptionHandler(ExamException.class)
	ProblemDetail handleRefusal(ExamException exception) {
		var detail = ProblemDetail.forStatusAndDetail(exception.reason() == Reason.INVALID_REQUEST ? HttpStatus.BAD_REQUEST : HttpStatus.CONFLICT,
			exception.getMessage());
		detail.setProperty("code", exception.reason().name());
		return detail;
	}
}
