package com.galactique.gestionecole.tuition.api.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.galactique.gestionecole.tuition.application.PaymentChangePendingException;
import com.galactique.gestionecole.tuition.application.PaymentChangeSelfApprovalException;

@RestControllerAdvice(basePackages = "com.galactique.gestionecole.tuition.api.controller")
public class PaymentChangeExceptionHandler {
    @ExceptionHandler(PaymentChangePendingException.class)
    ProblemDetail pending(PaymentChangePendingException exception) { return problem("PAYMENT_CHANGE_PENDING",exception); }
    @ExceptionHandler(PaymentChangeSelfApprovalException.class)
    ProblemDetail selfApproval(PaymentChangeSelfApprovalException exception) { return problem("PAYMENT_CHANGE_SELF_APPROVAL",exception); }
    private static ProblemDetail problem(String code,RuntimeException exception) {
        var problem=ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,exception.getMessage());
        problem.setProperty("code",code);return problem;
    }
}
