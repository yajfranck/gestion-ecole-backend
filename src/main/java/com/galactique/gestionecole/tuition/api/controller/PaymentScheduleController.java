package com.galactique.gestionecole.tuition.api.controller;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.tuition.api.dto.*;
import com.galactique.gestionecole.tuition.api.dto.PaymentScheduleOperations.*;
import com.galactique.gestionecole.tuition.application.*;
import com.galactique.gestionecole.tuition.domain.PaymentScheduleRepository.*;

@RestController
public class PaymentScheduleController {
    private static final String SCHOOL="/api/v1/establishments/{establishmentId}";
    private static final String YEAR=SCHOOL+"/school-years/{academicYearId}";
    private static final String STUDENT=YEAR+"/students/{studentId}";
    private final PaymentScheduleApplicationService service;
    private final PaymentScheduleManager manager;
    public PaymentScheduleController(PaymentScheduleApplicationService service,PaymentScheduleManager manager) { this.service=service;this.manager=manager; }
    private EmployeeActor actor(Authentication auth) { return new EmployeeActor(auth.getName()); }
    @GetMapping(SCHOOL+"/payment-plans")
    @PreAuthorize("hasAuthority('can_payment_plan_read')")
    public List<PaymentPlanResponse> plans(@PathVariable UUID establishmentId,Authentication auth) {
        return service.plans(establishmentId,actor(auth)).stream().map(PaymentPlanResponse::from).toList();
    }
    @PostMapping(SCHOOL+"/payment-plans")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('can_payment_plan_create')")
    public PaymentPlanResponse create(@PathVariable UUID establishmentId,@Valid @RequestBody CreatePaymentPlanRequest r,Authentication auth) {
        return PaymentPlanResponse.from(service.createPlan(establishmentId,new PaymentScheduleCommands.Plan(r.feeTypeId(),r.feeId(),r.academicYearId(),classTargets(r),r.studentIds(),r.enrollmentType(),r.name(),Boolean.TRUE.equals(r.defaultPlan()),r.replacesPlanId(),r.terms()),actor(auth)));
    }
    /** {@code schoolClassId} reste accepté pour les clients antérieurs aux portées multiples. */
    private static List<UUID> classTargets(CreatePaymentPlanRequest r) {
        if(r.schoolClassId()==null) { return r.schoolClassIds(); }
        if(r.schoolClassIds()!=null && !r.schoolClassIds().isEmpty()) { throw new TuitionValidationException("Provide either schoolClassId or schoolClassIds"); }
        return List.of(r.schoolClassId());
    }
    @DeleteMapping(SCHOOL+"/payment-plans/{planId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('can_payment_plan_delete')")
    public void disable(@PathVariable UUID establishmentId,@PathVariable UUID planId,Authentication auth) { service.disablePlan(establishmentId,planId,actor(auth)); }
    @PostMapping(YEAR+"/enrollment-finance/preview")
    @PreAuthorize("hasAuthority('can_payment_schedule_read')")
    public EnrollmentFinancePreviewResponse preview(@PathVariable UUID establishmentId,@PathVariable UUID academicYearId,
        @Valid @RequestBody EnrollmentFinancePreviewRequest r,Authentication auth) {
        return EnrollmentFinancePreviewResponse.from(service.preview(establishmentId,academicYearId,new PaymentScheduleCommands.Preview(r.studentId(),r.schoolClassId(),
            r.financialSelections()==null?List.of():r.financialSelections().stream().map(com.galactique.gestionecole.enrollments.api.dto.EnrollmentFinancialSelectionRequest::toCommand).toList()),actor(auth)));
    }
    @GetMapping(STUDENT+"/financial-summary")
    @PreAuthorize("hasAuthority('can_payment_schedule_read')")
    public StudentFinancialSummaryResponse summary(@PathVariable UUID establishmentId,@PathVariable UUID academicYearId,@PathVariable UUID studentId,Authentication auth) {
        return StudentFinancialSummaryResponse.from(service.summary(establishmentId,academicYearId,studentId,actor(auth)));
    }
    @GetMapping(YEAR+"/payment-installments")
    @PreAuthorize("hasAuthority('can_payment_schedule_read')")
    public List<PaymentScheduleResponse.InstallmentResponse> installments(@PathVariable UUID establishmentId,@PathVariable UUID academicYearId,
        @RequestParam(required=false) UUID studentId,@RequestParam(required=false) UUID schoolClassId,
        @RequestParam(required=false) UUID feeTypeId,@RequestParam(required=false) LocalDate from,@RequestParam(required=false) LocalDate to,
        @RequestParam(required=false) String status,@RequestParam(defaultValue="false") boolean overdueOnly,
        @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="50") int size,Authentication auth) {
        // Access is checked before reading the school timezone.
        service.requireSchool(establishmentId,actor(auth));
        LocalDate asOf=manager.today(establishmentId);
        var filter=new Filter(studentId,schoolClassId,feeTypeId,from,to,status,overdueOnly,asOf,page,size);
        return service.installments(establishmentId,academicYearId,filter,actor(auth)).stream().map(i->PaymentScheduleResponse.InstallmentResponse.from(i,asOf)).toList();
    }
    @PostMapping(STUDENT+"/payment-batches")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('can_payment_record') and (#r.allocations()==null or #r.allocations().isEmpty() or hasAuthority('can_payment_allocate')) and (#r.derogationReason()==null or hasAuthority('can_payment_schedule_override'))")
    public PaymentBatchResponse batch(@PathVariable UUID establishmentId,@PathVariable UUID academicYearId,@PathVariable UUID studentId,
        @RequestHeader("Idempotency-Key") String key,@Valid @RequestBody PaymentBatchRequest r,Authentication auth) {
        var result=service.batch(establishmentId,academicYearId,studentId,key,new PaymentScheduleCommands.Batch(r.amount(),r.currency(),r.paymentMethodCode(),r.reference(),Boolean.TRUE.equals(r.acceptOverpayment()),Boolean.TRUE.equals(r.useCredit()),
            r.allocations()==null?List.of():r.allocations().stream().map(a->new PaymentScheduleCommands.Allocation(a.installmentId(),a.amount())).toList(),r.description(),r.derogationReason()),actor(auth));
        return new PaymentBatchResponse(result.id(),result.receiptNumber(),result.receivedAmount(),result.appliedAmount(),result.creditedAmount(),result.currency(),result.fromCredit(),result.payments().stream().map(TuitionPaymentResponse::from).toList());
    }
    @PostMapping(STUDENT+"/payment-schedules/{chargeId}/adjustments")
    @PreAuthorize("hasAuthority('can_payment_schedule_update') and ((#r.kind().name()!='DISCOUNT' and #r.kind().name()!='WAIVE' and #r.kind().name()!='CANCEL') or hasAuthority('can_payment_schedule_override'))")
    public PaymentScheduleResponse adjust(@PathVariable UUID establishmentId,@PathVariable UUID academicYearId,@PathVariable UUID studentId,@PathVariable UUID chargeId,
        @RequestHeader("Idempotency-Key") String key,@Valid @RequestBody PaymentScheduleAdjustmentRequest r,Authentication auth) {
        return PaymentScheduleResponse.from(service.adjust(establishmentId,academicYearId,studentId,chargeId,key,new PaymentScheduleCommands.Adjustment(
            PaymentScheduleCommands.AdjustmentKind.valueOf(r.kind().name()),r.installmentId(),r.dueOn(),r.graceDays(),r.discountAmount(),
            r.installments()==null?List.of():r.installments().stream().map(i->new PaymentScheduleCommands.Item(i.label(),i.amount(),i.dueOn(),i.graceDays())).toList(),r.reason()),actor(auth)));
    }
    @PostMapping(YEAR+"/payments/{paymentId}/reversals")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('can_payment_refund')")
    public ReversalResponse reverse(@PathVariable UUID establishmentId,@PathVariable UUID academicYearId,@PathVariable UUID paymentId,
        @RequestHeader("Idempotency-Key") String key,@Valid @RequestBody ReversePaymentRequest r,Authentication auth) {
        return new ReversalResponse(service.reverse(establishmentId,academicYearId,paymentId,key,new PaymentScheduleCommands.Reverse(r.amount(),PaymentScheduleCommands.ReversalKind.valueOf(r.kind().name()),r.reason()),actor(auth)));
    }
    @GetMapping(STUDENT+"/payment-schedules/{chargeId}/events")
    @PreAuthorize("hasAuthority('can_payment_schedule_read')")
    public HistoryResponse events(@PathVariable UUID establishmentId,@PathVariable UUID academicYearId,@PathVariable UUID studentId,@PathVariable UUID chargeId,Authentication auth) {
        return new HistoryResponse(service.events(establishmentId,academicYearId,studentId,chargeId,actor(auth)));
    }
    @GetMapping(SCHOOL+"/payment-reminder-settings")
    @PreAuthorize("hasAuthority('can_payment_schedule_read')")
    public ReminderSettingsResponse settings(@PathVariable UUID establishmentId,Authentication auth) { return new ReminderSettingsResponse(service.reminderSettings(establishmentId,actor(auth))); }
    @PutMapping(SCHOOL+"/payment-reminder-settings")
    @PreAuthorize("hasAuthority('can_payment_reminder_update')")
    public ReminderSettingsResponse settings(@PathVariable UUID establishmentId,@Valid @RequestBody ReminderSettingsRequest r,Authentication auth) {
        return new ReminderSettingsResponse(service.reminders(establishmentId,r.enabled(),r.daysBefore(),r.repeatDays(),r.zoneId(),actor(auth)));
    }
    @GetMapping(SCHOOL+"/payment-notifications")
    @PreAuthorize("hasAuthority('can_payment_schedule_read')")
    public NotificationsResponse notifications(@PathVariable UUID establishmentId,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="50") int size,Authentication auth) {
        return new NotificationsResponse(service.notifications(establishmentId,page,size,actor(auth)));
    }
    @GetMapping("/api/v1/guardian/payment-notifications")
    @PreAuthorize("hasAuthority('can_guardian_read_children')")
    public NotificationsResponse guardianNotifications(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="50") int size,Authentication auth) {
        return new NotificationsResponse(service.guardianNotifications(page,size,actor(auth)));
    }
    @PostMapping(SCHOOL+"/students/{studentId}/credit-refunds")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('can_payment_refund')")
    public CreditResponse refundCredit(@PathVariable UUID establishmentId,@PathVariable UUID studentId,@RequestHeader("Idempotency-Key") String key,
        @Valid @RequestBody CreditRefundRequest r,Authentication auth) {
        return new CreditResponse(service.refundCredit(establishmentId,studentId,key,r.currency(),r.amount(),r.reason(),actor(auth)));
    }
    @PostMapping(YEAR+"/enrollments/{enrollmentId}/cancellation")
    @PreAuthorize("hasAuthority('can_enrollment_cancel') and hasAuthority('can_payment_schedule_override')")
    public EnrollmentCancellationResponse cancelEnrollment(@PathVariable UUID establishmentId,@PathVariable UUID academicYearId,
        @PathVariable UUID enrollmentId,@RequestHeader("Idempotency-Key") String key,@Valid @RequestBody EnrollmentCancellationRequest r,Authentication auth) {
        var result=service.cancelEnrollment(establishmentId,academicYearId,enrollmentId,key,r.reason(),actor(auth));
        return new EnrollmentCancellationResponse(com.galactique.gestionecole.enrollments.api.dto.EnrollmentResponse.from(result.enrollment()),
            result.schedules().stream().map(PaymentScheduleResponse::from).toList());
    }

}
