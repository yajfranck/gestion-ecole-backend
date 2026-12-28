package com.galactique.gestionecole.technicaladmins.api.exception;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.mail.MailException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.galactique.gestionecole.security.application.InvalidNewPasswordException;
import com.galactique.gestionecole.technicaladmins.api.controller.TechnicalAdminController;
import com.galactique.gestionecole.technicaladmins.application.InvalidTechnicalAdminInvitationException;
import com.galactique.gestionecole.technicaladmins.application.TechnicalAdminConflictException;
import com.galactique.gestionecole.technicaladmins.application.TechnicalAdminNotFoundException;

@RestControllerAdvice(basePackageClasses = TechnicalAdminController.class)
public class TechnicalAdminExceptionHandler {
	@ExceptionHandler(TechnicalAdminNotFoundException.class)
	public ProblemDetail notFound() {
		return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Technical administrator was not found");
	}

	@ExceptionHandler(TechnicalAdminConflictException.class)
	public ProblemDetail conflict(TechnicalAdminConflictException exception) {
		return problem(HttpStatus.CONFLICT, exception.getMessage(), exception.reason().name());
	}

	@ExceptionHandler(DataIntegrityViolationException.class)
	public ProblemDetail dataConflict() {
		return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "A record with the same unique value already exists");
	}

	@ExceptionHandler(InvalidTechnicalAdminInvitationException.class)
	public ProblemDetail invalidInvitation() {
		return ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, "Invitation token is invalid, expired, or already used");
	}

	@ExceptionHandler(InvalidNewPasswordException.class)
	public ProblemDetail invalidPassword(InvalidNewPasswordException exception) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
	}

	/** La fiche est enregistrée : seule l'invitation est à renvoyer. */
	@ExceptionHandler(MailException.class)
	public ProblemDetail mailFailure() {
		return problem(HttpStatus.SERVICE_UNAVAILABLE, "The record was saved but the invitation email could not be sent",
			"INVITATION_NOT_SENT");
	}

	private static ProblemDetail problem(HttpStatus status, String detail, String code) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
		problem.setProperty("code", code);
		return problem;
	}
}
