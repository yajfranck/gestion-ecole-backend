package com.galactique.gestionecole.tuition.api.exception;

import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import com.galactique.gestionecole.tuition.application.PaymentDescriptionRequiredException;

@RestControllerAdvice
public class PaymentDescriptionExceptionHandler {
    @ExceptionHandler(PaymentDescriptionRequiredException.class)
    ResponseEntity<ProblemDetail> invalid(PaymentDescriptionRequiredException ex) {
        var problem=ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,ex.getMessage());
        problem.setProperty("code","PAYMENT_DESCRIPTION_REQUIRED");return ResponseEntity.badRequest().body(problem);
    }
}
