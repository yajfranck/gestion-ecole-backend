package com.galactique.gestionecole.tuition.api.exception;

import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import com.galactique.gestionecole.tuition.application.PaymentOrderBlockedException;

@RestControllerAdvice
public class PaymentOrderExceptionHandler {
    @ExceptionHandler(PaymentOrderBlockedException.class)
    ResponseEntity<ProblemDetail> blocked(PaymentOrderBlockedException exception) {
        var problem=ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,exception.getMessage());
        problem.setProperty("code","PAYMENT_ORDER_BLOCKED");
        problem.setProperty("mode",exception.eligibility().mode());
        problem.setProperty("blockingFees",exception.eligibility().blockingFees());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }
}
