package com.galactique.gestionecole.modules.api.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.galactique.gestionecole.establishments.application.EstablishmentNotFoundException;
import com.galactique.gestionecole.modules.api.controller.SchoolModuleController;
import com.galactique.gestionecole.modules.application.InvalidModuleRequestException;

@RestControllerAdvice(basePackageClasses = SchoolModuleController.class)
public class SchoolModuleExceptionHandler {
	@ExceptionHandler(EstablishmentNotFoundException.class)
	public ProblemDetail notFound() {
		return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Establishment was not found or is closed");
	}

	@ExceptionHandler(InvalidModuleRequestException.class)
	public ProblemDetail invalid(InvalidModuleRequestException exception) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
	}
}
