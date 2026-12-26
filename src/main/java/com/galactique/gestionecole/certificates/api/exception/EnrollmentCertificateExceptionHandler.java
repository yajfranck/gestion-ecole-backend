package com.galactique.gestionecole.certificates.api.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.galactique.gestionecole.certificates.application.EnrollmentCertificateConflictException;
import com.galactique.gestionecole.certificates.application.EnrollmentCertificateGenerationException;
import com.galactique.gestionecole.certificates.application.EnrollmentCertificateNotSentException;
import com.galactique.gestionecole.enrollments.application.EnrollmentAccessDeniedException;
import com.galactique.gestionecole.enrollments.application.EnrollmentNotFoundException;
import com.galactique.gestionecole.guardians.application.GuardianAccessDeniedException;
import com.galactique.gestionecole.guardians.application.GuardianNotFoundException;

@RestControllerAdvice(basePackages = "com.galactique.gestionecole.certificates.api.controller")
public class EnrollmentCertificateExceptionHandler {
	@ExceptionHandler({EnrollmentNotFoundException.class, GuardianNotFoundException.class})
	ResponseEntity<ProblemDetail> handleNotFound() {
		return problem(HttpStatus.NOT_FOUND, "Student, enrollment, guardian, academic year, or establishment not found");
	}

	@ExceptionHandler({EnrollmentAccessDeniedException.class, GuardianAccessDeniedException.class})
	ResponseEntity<ProblemDetail> handleAccessDenied() {
		return problem(HttpStatus.FORBIDDEN, "Operation is outside the caller's establishment scope");
	}

	@ExceptionHandler(EnrollmentCertificateConflictException.class)
	ResponseEntity<ProblemDetail> handleConflict(EnrollmentCertificateConflictException exception) {
		var detail = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
		detail.setProperty("code", exception.reason().name());
		if (!exception.unpaidFeeTypes().isEmpty()) {
			detail.setProperty("unpaidFeeTypes", exception.unpaidFeeTypes());
		}
		return ResponseEntity.status(HttpStatus.CONFLICT).body(detail);
	}

	@ExceptionHandler(EnrollmentCertificateNotSentException.class)
	ResponseEntity<ProblemDetail> handleNotSent() {
		return problem(HttpStatus.BAD_GATEWAY, "The mail server did not accept the certificate; try again later");
	}

	@ExceptionHandler(EnrollmentCertificateGenerationException.class)
	ResponseEntity<ProblemDetail> handleGenerationFailure() {
		return problem(HttpStatus.INTERNAL_SERVER_ERROR, "The enrollment certificate could not be generated");
	}

	private ResponseEntity<ProblemDetail> problem(HttpStatus status, String detail) {
		return ResponseEntity.status(status).body(ProblemDetail.forStatusAndDetail(status, detail));
	}
}
