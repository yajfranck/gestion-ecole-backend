package com.galactique.gestionecole.guardians.api.exception;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mail.MailException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.galactique.gestionecole.guardians.application.GuardianAccessDeniedException;
import com.galactique.gestionecole.guardians.application.GuardianConflictException;
import com.galactique.gestionecole.guardians.application.GuardianIdentityConflictException;
import com.galactique.gestionecole.guardians.application.GuardianInvitationConflictException;
import com.galactique.gestionecole.guardians.application.GuardianNotFoundException;
import com.galactique.gestionecole.guardians.application.GuardianPortalValidationException;
import com.galactique.gestionecole.guardians.application.InvalidGuardianInvitationException;
import com.galactique.gestionecole.attendance.application.AttendanceAccessDeniedException;
import com.galactique.gestionecole.learning.application.LearningContentAccessDeniedException;
import com.galactique.gestionecole.learning.application.LearningContentConflictException;
import com.galactique.gestionecole.learning.application.LearningContentNotFoundException;
import com.galactique.gestionecole.learning.application.LearningContentValidationException;
import com.galactique.gestionecole.tuition.application.TuitionAccessDeniedException;

@RestControllerAdvice(basePackages = "com.galactique.gestionecole.guardians.api.controller")
public class GuardianExceptionHandler {
	@ExceptionHandler({GuardianNotFoundException.class, LearningContentNotFoundException.class})
	ResponseEntity<ProblemDetail> handleNotFound() {
		return problem(HttpStatus.NOT_FOUND, "Guardian or student not found in the establishment");
	}

	@ExceptionHandler({GuardianAccessDeniedException.class, LearningContentAccessDeniedException.class,
		AttendanceAccessDeniedException.class, TuitionAccessDeniedException.class})
	ResponseEntity<ProblemDetail> handleAccessDenied() {
		return problem(HttpStatus.FORBIDDEN, "Operation is outside the caller's establishment scope");
	}

	@ExceptionHandler({GuardianConflictException.class, LearningContentConflictException.class,
		DataIntegrityViolationException.class})
	ResponseEntity<ProblemDetail> handleConflict() {
		return problem(HttpStatus.CONFLICT, "Guardian already exists or is already linked to this student");
	}

	@ExceptionHandler(GuardianIdentityConflictException.class)
	ResponseEntity<ProblemDetail> handleIdentityConflict(GuardianIdentityConflictException exception) {
		var detail = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
		detail.setProperty("code", exception.reason().name());
		return ResponseEntity.status(HttpStatus.CONFLICT).body(detail);
	}

	/** La fiche est enregistrée et un lien déjà reçu reste valable : seule l'invitation est à renvoyer. */
	@ExceptionHandler(MailException.class)
	ResponseEntity<ProblemDetail> handleMailFailure() {
		var detail = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
			"The record was saved but the invitation email could not be sent");
		detail.setProperty("code", "INVITATION_NOT_SENT");
		return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(detail);
	}

	@ExceptionHandler(InvalidGuardianInvitationException.class)
	ResponseEntity<ProblemDetail> handleInvalidInvitation() {
		return problem(HttpStatus.UNAUTHORIZED, "Guardian invitation is invalid, expired, or already used");
	}

	@ExceptionHandler(GuardianInvitationConflictException.class)
	ResponseEntity<ProblemDetail> handleInvitationConflict() {
		return problem(HttpStatus.CONFLICT, "An account already exists for this email address");
	}

	@ExceptionHandler({GuardianPortalValidationException.class, LearningContentValidationException.class, IllegalArgumentException.class})
	ResponseEntity<ProblemDetail> handlePortalValidation() {
		return problem(HttpStatus.BAD_REQUEST, "The requested period or child details are invalid");
	}

	private ResponseEntity<ProblemDetail> problem(HttpStatus status, String detail) {
		return ResponseEntity.status(status).body(ProblemDetail.forStatusAndDetail(status, detail));
	}
}