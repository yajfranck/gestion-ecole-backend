package com.galactique.gestionecole.studentimports.api.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.galactique.gestionecole.schoolclasses.application.AcademicCalendarAccessDeniedException;
import com.galactique.gestionecole.schoolclasses.application.AcademicCalendarNotFoundException;
import com.galactique.gestionecole.studentimports.application.InvalidStudentImportFileException;
import com.galactique.gestionecole.studentimports.application.StudentImportAccessDeniedException;
import com.galactique.gestionecole.studentimports.application.StudentImportNotFoundException;

@RestControllerAdvice(basePackages = "com.galactique.gestionecole.studentimports.api.controller")
public class StudentImportExceptionHandler {
	@ExceptionHandler(InvalidStudentImportFileException.class)
	ResponseEntity<ProblemDetail> handleInvalidFile(InvalidStudentImportFileException exception) {
		return problem(HttpStatus.BAD_REQUEST, exception.getMessage());
	}

	@ExceptionHandler({StudentImportNotFoundException.class, AcademicCalendarNotFoundException.class})
	ResponseEntity<ProblemDetail> handleNotFound() {
		return problem(HttpStatus.NOT_FOUND, "Student import, academic year, or establishment not found");
	}

	@ExceptionHandler({StudentImportAccessDeniedException.class, AcademicCalendarAccessDeniedException.class})
	ResponseEntity<ProblemDetail> handleAccessDenied() {
		return problem(HttpStatus.FORBIDDEN, "Operation is outside the caller's establishment scope");
	}

	private ResponseEntity<ProblemDetail> problem(HttpStatus status, String detail) {
		return ResponseEntity.status(status).body(ProblemDetail.forStatusAndDetail(status, detail));
	}
}
