package com.galactique.gestionecole.tuition.api.exception;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.galactique.gestionecole.tuition.application.TuitionAccessDeniedException;
import com.galactique.gestionecole.tuition.application.TuitionConflictException;
import com.galactique.gestionecole.tuition.application.TuitionFeeTypeConflictException;
import com.galactique.gestionecole.tuition.application.TuitionNotFoundException;
import com.galactique.gestionecole.tuition.application.TuitionValidationException;

@RestControllerAdvice(basePackages = "com.galactique.gestionecole.tuition.api.controller")
public class TuitionExceptionHandler {
    @ExceptionHandler(com.galactique.gestionecole.tuition.application.ReceiptGenerationException.class)
    ResponseEntity<ProblemDetail> handleReceiptGeneration() {
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "Impossible de générer le reçu PDF. Réessayez ultérieurement.");
    }

	@ExceptionHandler(TuitionNotFoundException.class)
	ResponseEntity<ProblemDetail> handleNotFound() {
		return problem(HttpStatus.NOT_FOUND, "Tuition resource not found in the establishment");
	}

	@ExceptionHandler(TuitionAccessDeniedException.class)
	ResponseEntity<ProblemDetail> handleAccessDenied() {
		return problem(HttpStatus.FORBIDDEN, "Operation is outside the caller's establishment scope");
	}

	@ExceptionHandler({TuitionConflictException.class, DataIntegrityViolationException.class})
	ResponseEntity<ProblemDetail> handleConflict() {
		return problem(HttpStatus.CONFLICT, "Tuition operation conflicts with an existing balance or record");
	}

	@ExceptionHandler(com.galactique.gestionecole.tuition.application.FeeAlreadyBilledException.class)
	ResponseEntity<ProblemDetail> handleBilledFee(com.galactique.gestionecole.tuition.application.FeeAlreadyBilledException exception) {
		var detail = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
		detail.setProperty("code", "FEE_ALREADY_BILLED");
		return ResponseEntity.status(HttpStatus.CONFLICT).body(detail);
	}

	@ExceptionHandler({TuitionValidationException.class, IllegalArgumentException.class})
	ResponseEntity<ProblemDetail> handleInvalidRequest(RuntimeException exception) {
		return problem(HttpStatus.BAD_REQUEST, exception.getMessage());
	}

	@ExceptionHandler(TuitionFeeTypeConflictException.class)
	ResponseEntity<ProblemDetail> handleFeeTypeConflict(TuitionFeeTypeConflictException exception) {
		return problem(HttpStatus.CONFLICT, exception.getMessage());
	}

	@ExceptionHandler(com.galactique.gestionecole.tuition.application.CashClosingException.class)
	ResponseEntity<ProblemDetail> handleCashClosing(com.galactique.gestionecole.tuition.application.CashClosingException exception) {
		var status = exception.reason() == com.galactique.gestionecole.tuition.application.CashClosingException.Reason.DIFFERENCE_COMMENT_REQUIRED
			? HttpStatus.BAD_REQUEST : HttpStatus.CONFLICT;
		var detail = ProblemDetail.forStatusAndDetail(status, exception.getMessage());
		detail.setProperty("code", exception.reason().name());
		return ResponseEntity.status(status).body(detail);
	}

	private ResponseEntity<ProblemDetail> problem(HttpStatus status, String detail) {
		return ResponseEntity.status(status).body(ProblemDetail.forStatusAndDetail(status, detail));
	}
}
