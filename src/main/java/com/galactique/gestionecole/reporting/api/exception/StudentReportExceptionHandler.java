package com.galactique.gestionecole.reporting.api.exception;

import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import com.galactique.gestionecole.tuition.application.*;
import com.galactique.gestionecole.reporting.api.controller.StudentReportController;

@RestControllerAdvice(assignableTypes=StudentReportController.class)
public class StudentReportExceptionHandler {
    @ExceptionHandler(TuitionNotFoundException.class) ResponseEntity<ProblemDetail> missing() { return error(HttpStatus.NOT_FOUND,"Établissement ou année inaccessible."); }
    @ExceptionHandler(TuitionAccessDeniedException.class) ResponseEntity<ProblemDetail> denied() { return error(HttpStatus.FORBIDDEN,"Droits ou licence insuffisants."); }
    @ExceptionHandler(TuitionValidationException.class) ResponseEntity<ProblemDetail> invalid(TuitionValidationException ex) { return error(HttpStatus.BAD_REQUEST,ex.getMessage()); }
    private ResponseEntity<ProblemDetail> error(HttpStatus status,String message) { return ResponseEntity.status(status).body(ProblemDetail.forStatusAndDetail(status,message)); }
}
