package com.galactique.gestionecole.tuition.api.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.tuition.api.dto.AddTuitionFeeClassesRequest;
import com.galactique.gestionecole.tuition.api.dto.ApplyTuitionFeeRequest;
import com.galactique.gestionecole.tuition.api.dto.ApplyTuitionFeeResponse;
import com.galactique.gestionecole.tuition.api.dto.CreateTuitionFeeRequest;
import com.galactique.gestionecole.tuition.api.dto.CertificateRequirementRequest;
import com.galactique.gestionecole.tuition.api.dto.CreateTuitionFeeTypeRequest;
import com.galactique.gestionecole.tuition.api.dto.FeeCreationResponse;
import com.galactique.gestionecole.tuition.api.dto.OutstandingChargesResponse;
import com.galactique.gestionecole.tuition.api.dto.PaymentReceiptResponse;
import com.galactique.gestionecole.tuition.api.dto.RecordTuitionPaymentRequest;
import com.galactique.gestionecole.tuition.api.dto.RenamePaymentMethodRequest;
import com.galactique.gestionecole.tuition.api.dto.RenameTuitionFeeTypeRequest;
import com.galactique.gestionecole.tuition.api.dto.ReplacePaymentMethodsRequest;
import com.galactique.gestionecole.tuition.api.dto.UpdateTuitionFeeRequest;
import com.galactique.gestionecole.tuition.api.dto.StudentFeeChargeResponse;
import com.galactique.gestionecole.tuition.api.dto.TuitionFeeResponse;
import com.galactique.gestionecole.tuition.api.dto.TuitionFeeTypeResponse;
import com.galactique.gestionecole.tuition.api.dto.TuitionPaymentMethodResponse;
import com.galactique.gestionecole.tuition.api.dto.TuitionPaymentResponse;
import com.galactique.gestionecole.tuition.application.CreateTuitionFeeCommand;
import com.galactique.gestionecole.tuition.application.TuitionApplicationService;
import com.galactique.gestionecole.tuition.domain.OutstandingChargeRepository.DueStatus;

import jakarta.validation.Valid;

@RestController
public class TuitionController {
	private final TuitionApplicationService tuitionApplicationService;
    private final com.galactique.gestionecole.tuition.application.PaymentScheduleApplicationService paymentSchedules;

	public TuitionController(TuitionApplicationService tuitionApplicationService, com.galactique.gestionecole.tuition.application.PaymentScheduleApplicationService paymentSchedules) {
		this.tuitionApplicationService = tuitionApplicationService;
        this.paymentSchedules = paymentSchedules;
	}

	@GetMapping("/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/tuition-fees")
	@PreAuthorize("hasAuthority('can_tuition_read')")
	public List<TuitionFeeResponse> getFees(@PathVariable UUID establishmentId,
		@PathVariable UUID academicYearId, Authentication authentication) {
		var actor = toActor(authentication);
		var billed = tuitionApplicationService.findBilledFeeIds(establishmentId, academicYearId, actor);
		return tuitionApplicationService.findFees(establishmentId, academicYearId, actor)
			.stream().map(fee -> TuitionFeeResponse.from(fee, billed.contains(fee.id()))).toList();
	}

	@GetMapping("/api/v1/establishments/{establishmentId}/tuition-fee-types")
	@PreAuthorize("hasAuthority('can_tuition_fee_type_read')")
	public List<TuitionFeeTypeResponse> getFeeTypes(@PathVariable UUID establishmentId, Authentication authentication) {
		return tuitionApplicationService.findFeeTypes(establishmentId, toActor(authentication)).stream()
			.map(TuitionFeeTypeResponse::from).toList();
	}

	@PostMapping("/api/v1/establishments/{establishmentId}/tuition-fee-types")
	@PreAuthorize("hasAuthority('can_tuition_fee_type_create')")
	@ResponseStatus(HttpStatus.CREATED)
	public TuitionFeeTypeResponse createFeeType(@PathVariable UUID establishmentId,
		@Valid @RequestBody CreateTuitionFeeTypeRequest request, Authentication authentication) {
		return TuitionFeeTypeResponse.from(tuitionApplicationService.createFeeType(
			establishmentId, request.code(), request.name(), toActor(authentication)));
	}

	@PatchMapping("/api/v1/establishments/{establishmentId}/tuition-fee-types/{feeTypeId}")
	@PreAuthorize("hasAuthority('can_tuition_fee_type_update')")
	public TuitionFeeTypeResponse renameFeeType(@PathVariable UUID establishmentId, @PathVariable UUID feeTypeId,
		@Valid @RequestBody RenameTuitionFeeTypeRequest request, Authentication authentication) {
		return TuitionFeeTypeResponse.from(tuitionApplicationService.renameFeeType(
			establishmentId, feeTypeId, request.name(), toActor(authentication)));
	}

	/** Choisit si ce type de frais doit être soldé avant la délivrance du certificat de scolarité. */
	@PutMapping("/api/v1/establishments/{establishmentId}/tuition-fee-types/{feeTypeId}/certificate-requirement")
	@PreAuthorize("hasAuthority('can_tuition_fee_type_update')")
	public TuitionFeeTypeResponse requireForCertificate(@PathVariable UUID establishmentId, @PathVariable UUID feeTypeId,
		@Valid @RequestBody CertificateRequirementRequest request, Authentication authentication) {
		return TuitionFeeTypeResponse.from(tuitionApplicationService.requireFeeTypeForCertificate(
			establishmentId, feeTypeId, request.required(), toActor(authentication)));
	}

	@DeleteMapping("/api/v1/establishments/{establishmentId}/tuition-fee-types/{feeTypeId}")
	@PreAuthorize("hasAuthority('can_tuition_fee_type_delete')")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void deleteFeeType(@PathVariable UUID establishmentId, @PathVariable UUID feeTypeId,
		Authentication authentication) {
		tuitionApplicationService.deleteFeeType(establishmentId, feeTypeId, toActor(authentication));
	}

	@PostMapping("/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/tuition-fees")
	@PreAuthorize("hasAuthority('can_tuition_create') and (#request.paymentTerms() == null or hasAuthority('can_payment_plan_create'))"
		+ " and (#request.deferralApprovalReason() == null or hasAuthority('can_payment_schedule_override'))")
	@ResponseStatus(HttpStatus.CREATED)
	public FeeCreationResponse createFee(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId,
		@Valid @RequestBody CreateTuitionFeeRequest request, Authentication authentication) {
		return FeeCreationResponse.from(tuitionApplicationService.createFee(establishmentId, academicYearId,
			new CreateTuitionFeeCommand(request.name(), request.amount(), request.currency(), request.dueDate(),
				request.feeTypeId(), request.schoolClassId(), request.studentId(), request.schoolClassIds(), request.paymentTerms(), request.description(),
				request.deferralApprovalReason()), toActor(authentication)));
	}

	/** Modifie un frais ; les élèves inscrits des classes ajoutées sont facturés aussitôt. */
	@PutMapping("/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/tuition-fees/{feeId}")
	@PreAuthorize("hasAuthority('can_tuition_create') and (#request.paymentTerms() == null or hasAuthority('can_payment_plan_create'))"
		+ " and (#request.removePaymentTerms() != true or hasAuthority('can_payment_plan_delete'))"
		+ " and (#request.deferralApprovalReason() == null"
		+ " or hasAuthority('can_payment_schedule_override'))")
	public FeeCreationResponse updateFee(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId,
		@PathVariable UUID feeId, @Valid @RequestBody UpdateTuitionFeeRequest request, Authentication authentication) {
		return FeeCreationResponse.from(tuitionApplicationService.updateFee(establishmentId, academicYearId, feeId,
			request.toCommand(), toActor(authentication)));
	}

	/** Étend un frais de classes à d’autres classes et facture aussitôt leurs élèves inscrits. */
	@PostMapping("/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/tuition-fees/{feeId}/classes")
	@PreAuthorize("hasAuthority('can_tuition_create') and (#request.deferralApprovalReason() == null"
		+ " or hasAuthority('can_payment_schedule_override'))")
	public FeeCreationResponse addFeeClasses(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId,
		@PathVariable UUID feeId, @Valid @RequestBody AddTuitionFeeClassesRequest request, Authentication authentication) {
		return FeeCreationResponse.from(tuitionApplicationService.addFeeClasses(establishmentId, academicYearId, feeId,
			request.schoolClassIds(), request.deferralApprovalReason(), toActor(authentication)));
	}

	@PostMapping("/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/tuition-fees/{feeId}/apply")
	@PreAuthorize("hasAuthority('can_tuition_apply') and (#request == null or #request.deferralApprovalReason() == null"
		+ " or hasAuthority('can_payment_schedule_override'))")
	public ApplyTuitionFeeResponse applyFee(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId,
		@PathVariable UUID feeId, @Valid @RequestBody(required = false) ApplyTuitionFeeRequest request,
		Authentication authentication) {
		return new ApplyTuitionFeeResponse(tuitionApplicationService.applyFee(
			establishmentId, academicYearId, feeId, request == null ? null : request.deferralApprovalReason(),
			toActor(authentication)));
	}

	@GetMapping("/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/tuition-fees/outstanding")
	@PreAuthorize("hasAuthority('can_tuition_outstanding_read')")
	public OutstandingChargesResponse getOutstanding(@PathVariable UUID establishmentId,
		@PathVariable UUID academicYearId, @RequestParam(defaultValue = "0") int page,
		@RequestParam(defaultValue = "20") int size, @RequestParam(required = false) String search,
		@RequestParam(required = false) DueStatus dueStatus, @RequestParam(required = false) UUID feeTypeId,
		@RequestParam(required = false) UUID schoolClassId,
		Authentication authentication) {
		return OutstandingChargesResponse.from(tuitionApplicationService.findOutstanding(establishmentId, academicYearId,
			new TuitionApplicationService.OutstandingFilter(search, schoolClassId, feeTypeId, dueStatus, page, size),
			toActor(authentication)));
	}

	/** Versements de l’année, tous élèves confondus, du plus récent au plus ancien. */
	@GetMapping("/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/payments")
	@PreAuthorize("hasAuthority('can_tuition_read')")
	public com.galactique.gestionecole.tuition.api.dto.PaymentHistoryResponse getPaymentHistory(@PathVariable UUID establishmentId,
		@PathVariable UUID academicYearId, @RequestParam(defaultValue = "0") int page,
		@RequestParam(defaultValue = "10") int size, @RequestParam(required = false) String search,
		@RequestParam(required = false) UUID schoolClassId, @RequestParam(required = false) UUID feeTypeId,
		@RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate from,
		@RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate to,
		Authentication authentication) {
		return com.galactique.gestionecole.tuition.api.dto.PaymentHistoryResponse.from(tuitionApplicationService.findPaymentHistory(establishmentId,
			academicYearId, new TuitionApplicationService.PaymentHistoryFilter(search, schoolClassId, feeTypeId, from, to, page, size),
			toActor(authentication)));
	}

	@GetMapping("/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/students/{studentId}/tuition-fees")
	@PreAuthorize("hasAuthority('can_tuition_read')")
	public List<StudentFeeChargeResponse> getStudentCharges(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId,
		@PathVariable UUID studentId, Authentication authentication) {
		return tuitionApplicationService.findStudentCharges(establishmentId, academicYearId, studentId, toActor(authentication))
			.stream().map(StudentFeeChargeResponse::from).toList();
	}

	@PostMapping("/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/students/{studentId}/tuition-fees/{chargeId}/payments")
	@PreAuthorize("hasAuthority('can_payment_record') and (#request.derogationReason() == null or hasAuthority('can_payment_schedule_override'))")
	@ResponseStatus(HttpStatus.CREATED)
	public TuitionPaymentResponse recordPayment(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId, @PathVariable UUID studentId,
		@PathVariable UUID chargeId, @Valid @RequestBody RecordTuitionPaymentRequest request,
        @org.springframework.web.bind.annotation.RequestHeader(value="Idempotency-Key",required=false) String key,
		Authentication authentication) {
        if (key != null) {
            return TuitionPaymentResponse.from(paymentSchedules.singlePayment(establishmentId,academicYearId,studentId,chargeId,key,
                request.amount(),request.paymentMethodCode(),request.reference(),request.description(),request.derogationReason(),toActor(authentication)));
        }
		return TuitionPaymentResponse.from(tuitionApplicationService.recordPayment(establishmentId, academicYearId,
			studentId, chargeId, request.amount(), request.paymentMethodCode(), request.reference(), request.description(), request.derogationReason(), toActor(authentication)).payment());
	}

	@GetMapping("/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/payments/{paymentId}/receipt")
	@PreAuthorize("hasAuthority('can_payment_receipt_read')")
	public PaymentReceiptResponse getReceipt(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId, @PathVariable UUID paymentId,
		Authentication authentication) {
		return PaymentReceiptResponse.from(tuitionApplicationService.findReceipt(
			establishmentId, academicYearId, paymentId, toActor(authentication)));
	}

	@GetMapping("/api/v1/establishments/{establishmentId}/payment-methods")
	@PreAuthorize("hasAuthority('can_tuition_read')")
	public List<TuitionPaymentMethodResponse> getPaymentMethods(@PathVariable UUID establishmentId,
		Authentication authentication) {
		return tuitionApplicationService.findPaymentMethods(establishmentId, toActor(authentication))
			.stream().map(TuitionPaymentMethodResponse::from).toList();
	}

	@PutMapping("/api/v1/establishments/{establishmentId}/payment-methods")
	@PreAuthorize("hasAuthority('can_payment_method_update')")
	public List<TuitionPaymentMethodResponse> replacePaymentMethods(@PathVariable UUID establishmentId,
		@Valid @RequestBody ReplacePaymentMethodsRequest request, Authentication authentication) {
		List<TuitionApplicationService.PaymentMethodInput> methods = request.methods().stream()
			.map(method -> new TuitionApplicationService.PaymentMethodInput(method.code(), method.name())).toList();
		return tuitionApplicationService.replacePaymentMethods(establishmentId, methods, toActor(authentication))
			.stream().map(TuitionPaymentMethodResponse::from).toList();
	}

	@PatchMapping("/api/v1/establishments/{establishmentId}/payment-methods/{code}")
	@PreAuthorize("hasAuthority('can_payment_method_update')")
	public TuitionPaymentMethodResponse renamePaymentMethod(@PathVariable UUID establishmentId,
		@PathVariable String code, @Valid @RequestBody RenamePaymentMethodRequest request,
		Authentication authentication) {
		return TuitionPaymentMethodResponse.from(tuitionApplicationService.renamePaymentMethod(
			establishmentId, code, request.name(), toActor(authentication)));
	}

	@DeleteMapping("/api/v1/establishments/{establishmentId}/payment-methods/{code}")
	@PreAuthorize("hasAuthority('can_payment_method_delete')")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void deletePaymentMethod(@PathVariable UUID establishmentId, @PathVariable String code,
		Authentication authentication) {
		tuitionApplicationService.deletePaymentMethod(establishmentId, code, toActor(authentication));
	}

	private EmployeeActor toActor(Authentication authentication) {
		return new EmployeeActor(authentication.getName());
	}
}
