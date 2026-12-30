package com.galactique.gestionecole.enrollments.api.exception;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.galactique.gestionecole.enrollments.application.ClassroomAssignmentRejectedException;
import com.galactique.gestionecole.enrollments.application.ClassroomAssignmentValidationException;
import com.galactique.gestionecole.enrollments.application.EnrollmentAccessDeniedException;
import com.galactique.gestionecole.enrollments.application.EnrollmentClassroomCapacityException;
import com.galactique.gestionecole.enrollments.application.EnrollmentConflictException;
import com.galactique.gestionecole.enrollments.application.EnrollmentNotFoundException;
import com.galactique.gestionecole.enrollments.application.EnrollmentPaymentConflictException;
import com.galactique.gestionecole.enrollments.application.EnrollmentPaymentNotAllowedException;
import com.galactique.gestionecole.enrollments.application.EnrollmentPaymentValidationException;
import com.galactique.gestionecole.students.application.StudentConflictException;
import com.galactique.gestionecole.students.application.StudentReintegrationRequiredException;

@RestControllerAdvice(basePackages = "com.galactique.gestionecole.enrollments.api")
public class EnrollmentExceptionHandler {
	@ExceptionHandler(EnrollmentNotFoundException.class)
	ResponseEntity<ProblemDetail> handleNotFound() {
		return problem(HttpStatus.NOT_FOUND, "Student, enrollment, classroom, class, academic year, or establishment not found");
	}

	@ExceptionHandler(EnrollmentAccessDeniedException.class)
	ResponseEntity<ProblemDetail> handleAccessDenied() {
		return problem(HttpStatus.FORBIDDEN, "Operation is outside the caller's establishment scope");
	}

	@ExceptionHandler({EnrollmentConflictException.class, DataIntegrityViolationException.class})
	ResponseEntity<ProblemDetail> handleConflict() {
		return problem(HttpStatus.CONFLICT, "Student already has an enrollment for this academic year");
	}

	@ExceptionHandler(StudentReintegrationRequiredException.class)
	ResponseEntity<ProblemDetail> handleReintegrationRequired(StudentReintegrationRequiredException exception) {
		var detail = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
		detail.setProperty("code", "STUDENT_REINTEGRATION_REQUIRED");
		return ResponseEntity.status(HttpStatus.CONFLICT).body(detail);
	}

	/** Nouvel élève refusé, par exemple pour un matricule national déjà attribué. */
	@ExceptionHandler(StudentConflictException.class)
	ResponseEntity<ProblemDetail> handleStudentConflict(StudentConflictException exception) {
		var detail = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
		if (exception.code() != null) {
			detail.setProperty("code", exception.code());
		}
		return ResponseEntity.status(HttpStatus.CONFLICT).body(detail);
	}

	@ExceptionHandler(EnrollmentClassroomCapacityException.class)
	ResponseEntity<ProblemDetail> handleClassroomCapacity() {
		return problem(HttpStatus.CONFLICT, "The classroom has reached its maximum student capacity");
	}

	private ResponseEntity<ProblemDetail> problem(HttpStatus status, String detail) {
		return ResponseEntity.status(status).body(ProblemDetail.forStatusAndDetail(status, detail));
	}

	@ExceptionHandler(IllegalArgumentException.class)
	ResponseEntity<ProblemDetail> handleInvalidRequest() {
		return problem(HttpStatus.BAD_REQUEST, "Invalid enrollment data; select classroomId when the class has multiple or no active classrooms");
	}

	@ExceptionHandler(EnrollmentPaymentNotAllowedException.class)
	ResponseEntity<ProblemDetail> handlePaymentNotAllowed(EnrollmentPaymentNotAllowedException exception) {
		var detail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
		detail.setProperty("code", "ENROLLMENT_PAYMENT_NOT_ALLOWED");
		return ResponseEntity.badRequest().body(detail);
	}

	@ExceptionHandler(EnrollmentPaymentConflictException.class)
	ResponseEntity<ProblemDetail> handlePaymentConflict() {
		return problem(HttpStatus.CONFLICT, "The payment terms conflict with an existing payment or schedule");
	}

	@ExceptionHandler(EnrollmentPaymentValidationException.class)
	ResponseEntity<ProblemDetail> handleInvalidPayment(EnrollmentPaymentValidationException exception) {
		return problem(HttpStatus.BAD_REQUEST, exception.getMessage());
	}

	@ExceptionHandler(ClassroomAssignmentValidationException.class)
	ResponseEntity<ProblemDetail> handleInvalidAssignment(ClassroomAssignmentValidationException exception) {
		return problem(HttpStatus.BAD_REQUEST, exception.getMessage());
	}

	@ExceptionHandler(ClassroomAssignmentRejectedException.class)
	ResponseEntity<ProblemDetail> handleAssignmentRejected(ClassroomAssignmentRejectedException exception) {
		var detail = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
		detail.setProperty("code", exception.reason().name());
		switch (exception.reason()) {
			case NOT_ENROLLED_IN_CLASS, ENROLLED_IN_OTHER_CLASS -> detail.setProperty("studentIds", exception.studentIds());
			case ASSIGNMENT_BLOCKING_FEE_UNPAID -> detail.setProperty("students", exception.blockedStudents());
			case CLASSROOM_CAPACITY_EXCEEDED -> {
				detail.setProperty("remainingSeats", exception.remainingSeats());
				detail.setProperty("requestedCount", exception.requestedCount());
			}
		}
		return ResponseEntity.status(HttpStatus.CONFLICT).body(detail);
	}
}
