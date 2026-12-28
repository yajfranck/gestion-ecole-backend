package com.galactique.gestionecole.tuition.api.controller;

import java.util.UUID;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.shared.api.dto.PageResponse;
import com.galactique.gestionecole.tuition.api.dto.*;
import com.galactique.gestionecole.tuition.api.dto.PaymentChangeDtos.*;
import com.galactique.gestionecole.tuition.api.dto.PaymentScheduleOperations.CreditRefundRequest;
import com.galactique.gestionecole.tuition.application.PaymentChangeService;
import com.galactique.gestionecole.tuition.domain.PaymentChange;

/** Demandes d'opérations financières sensibles et leur double validation. */
@RestController
public class PaymentChangeController {
    private static final String CHANGES="/api/v1/establishments/{establishmentId}/payment-changes";
    private static final String YEAR=CHANGES+"/school-years/{academicYearId}";
    private final PaymentChangeService service;
    public PaymentChangeController(PaymentChangeService service) { this.service=service; }
    private static EmployeeActor actor(Authentication auth) { return new EmployeeActor(auth.getName()); }

    @GetMapping(CHANGES)
    @PreAuthorize("hasAuthority('can_payment_change_read')")
    public PageResponse<PaymentChangeResponse> search(@PathVariable UUID establishmentId,@RequestParam(required=false) PaymentChange.Status status,
        @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,Authentication auth) {
        boolean reviewer=auth.getAuthorities().stream().anyMatch(a->"can_payment_change_review".equals(a.getAuthority()));
        var result=service.search(establishmentId,status,page,size,reviewer,actor(auth));
        return PageResponse.of(result.map(change->PaymentChangeResponse.from(change,auth.getName())));
    }
    /** Compteur affiché dans l'en-tête du client, relu régulièrement. */
    @GetMapping(CHANGES+"/pending-count")
    @PreAuthorize("hasAuthority('can_payment_change_review')")
    public PendingCountResponse pendingCount(@PathVariable UUID establishmentId,Authentication auth) {
        return new PendingCountResponse(service.countPending(establishmentId,actor(auth)));
    }
    @PostMapping(CHANGES+"/payment-plans")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('can_payment_change_create')")
    public PaymentChangeResponse plan(@PathVariable UUID establishmentId,@RequestHeader("Idempotency-Key") String key,
        @Valid @RequestBody PaymentPlanChangeRequest request,Authentication auth) {
        return PaymentChangeResponse.from(service.requestPlan(establishmentId,key,request.plan().toCommand(),request.reason(),actor(auth)),auth.getName());
    }
    @PostMapping(YEAR+"/fee-collections")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('can_payment_change_create')")
    public PaymentChangeResponse collection(@PathVariable UUID establishmentId,@PathVariable UUID academicYearId,@RequestHeader("Idempotency-Key") String key,
        @Valid @RequestBody CollectFeeRequest request,Authentication auth) {
        return PaymentChangeResponse.from(service.requestCollection(establishmentId,key,
            new PaymentChangeService.Collection(academicYearId,request.toCommand()),actor(auth)),auth.getName());
    }
    @PostMapping(YEAR+"/students/{studentId}/payment-schedules/{chargeId}/adjustments")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('can_payment_change_create')")
    public PaymentChangeResponse adjustment(@PathVariable UUID establishmentId,@PathVariable UUID academicYearId,@PathVariable UUID studentId,
        @PathVariable UUID chargeId,@RequestHeader("Idempotency-Key") String key,@Valid @RequestBody PaymentScheduleAdjustmentRequest request,Authentication auth) {
        return PaymentChangeResponse.from(service.requestAdjustment(establishmentId,key,
            new PaymentChangeService.Adjustment(academicYearId,studentId,chargeId,request.toCommand()),actor(auth)),auth.getName());
    }
    @PostMapping(YEAR+"/payments/{paymentId}/reversals")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('can_payment_change_create')")
    public PaymentChangeResponse reversal(@PathVariable UUID establishmentId,@PathVariable UUID academicYearId,@PathVariable UUID paymentId,
        @RequestHeader("Idempotency-Key") String key,@Valid @RequestBody ReversePaymentRequest request,Authentication auth) {
        return PaymentChangeResponse.from(service.requestReversal(establishmentId,key,
            new PaymentChangeService.Reversal(academicYearId,paymentId,request.toCommand()),actor(auth)),auth.getName());
    }
    @PostMapping(CHANGES+"/students/{studentId}/credit-refunds")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('can_payment_change_create')")
    public PaymentChangeResponse creditRefund(@PathVariable UUID establishmentId,@PathVariable UUID studentId,@RequestHeader("Idempotency-Key") String key,
        @Valid @RequestBody CreditRefundRequest request,Authentication auth) {
        return PaymentChangeResponse.from(service.requestCreditRefund(establishmentId,key,
            new PaymentChangeService.CreditRefund(studentId,request.currency(),request.amount(),request.reason()),actor(auth)),auth.getName());
    }
    @PostMapping(CHANGES+"/{changeId}/approval")
    @PreAuthorize("hasAuthority('can_payment_change_review')")
    public PaymentChangeResponse approve(@PathVariable UUID establishmentId,@PathVariable UUID changeId,@Valid @RequestBody ApprovalRequest request,Authentication auth) {
        return PaymentChangeResponse.from(service.approve(establishmentId,changeId,request.comment(),actor(auth)),auth.getName());
    }
    @PostMapping(CHANGES+"/{changeId}/rejection")
    @PreAuthorize("hasAuthority('can_payment_change_review')")
    public PaymentChangeResponse reject(@PathVariable UUID establishmentId,@PathVariable UUID changeId,@Valid @RequestBody RejectionRequest request,Authentication auth) {
        return PaymentChangeResponse.from(service.reject(establishmentId,changeId,request.comment(),actor(auth)),auth.getName());
    }
    @GetMapping(CHANGES+"/settings")
    @PreAuthorize("hasAuthority('can_payment_change_read')")
    public PaymentChangeService.SettingsView settings(@PathVariable UUID establishmentId,Authentication auth) {
        return service.settings(establishmentId,actor(auth));
    }
    @PutMapping(CHANGES+"/settings")
    @PreAuthorize("hasAuthority('can_payment_change_settings_update')")
    public PaymentChangeService.SettingsView settings(@PathVariable UUID establishmentId,@Valid @RequestBody SettingsRequest request,Authentication auth) {
        return service.saveSettings(establishmentId,request.approvalRequired(),request.delegateEmployeeId(),actor(auth));
    }
}
