package com.galactique.gestionecole.tuition.api.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.galactique.gestionecole.tuition.application.FeeDescriptionRequiredException;
import com.galactique.gestionecole.tuition.application.PaymentRuleException;

/** Sans restriction de package : ces règles s'appliquent aussi aux versements faits pendant une inscription. */
@RestControllerAdvice
public class PaymentRuleExceptionHandler {
    @ExceptionHandler(PaymentRuleException.class)
    ResponseEntity<ProblemDetail> rule(PaymentRuleException exception) {
        var problem=ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,exception.getMessage());
        problem.setProperty("code",exception.code());
        if(exception.expectedAmount()!=null) { problem.setProperty("expectedAmount",exception.expectedAmount()); }
        if(exception.discountAmount()!=null) { problem.setProperty("discountAmount",exception.discountAmount()); }
        if(exception.currency()!=null) { problem.setProperty("currency",exception.currency()); }
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }
    @ExceptionHandler(FeeDescriptionRequiredException.class)
    ResponseEntity<ProblemDetail> description(FeeDescriptionRequiredException exception) {
        var problem=ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,exception.getMessage());
        problem.setProperty("code","FEE_DESCRIPTION_REQUIRED");
        return ResponseEntity.badRequest().body(problem);
    }
}
