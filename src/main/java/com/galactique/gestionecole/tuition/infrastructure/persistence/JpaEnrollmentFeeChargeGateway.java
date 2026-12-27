package com.galactique.gestionecole.tuition.infrastructure.persistence;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.enrollments.application.EnrollmentFeeChargeGateway;
import com.galactique.gestionecole.enrollments.application.EnrollmentFinancialSelection;
import com.galactique.gestionecole.tuition.application.PaymentScheduleManager;
import com.galactique.gestionecole.tuition.application.PaymentScheduleApplicationService;
import com.galactique.gestionecole.tuition.domain.PaymentScheduleRepository;
import com.galactique.gestionecole.enrollments.application.EnrollmentAccessDeniedException;
import com.galactique.gestionecole.enrollments.application.EnrollmentNotFoundException;
import com.galactique.gestionecole.enrollments.application.EnrollmentPaymentConflictException;
import com.galactique.gestionecole.enrollments.application.EnrollmentPaymentInput;
import com.galactique.gestionecole.enrollments.application.EnrollmentPaymentReceipt;
import com.galactique.gestionecole.enrollments.application.EnrollmentPaymentRequiredException;
import com.galactique.gestionecole.enrollments.application.EnrollmentPaymentValidationException;
import com.galactique.gestionecole.enrollments.domain.Enrollment;
import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.licenses.domain.LicenseFeature;
import com.galactique.gestionecole.modules.domain.SchoolModule;
import com.galactique.gestionecole.students.domain.StudentRepository;
import com.galactique.gestionecole.tuition.application.TuitionConflictException;
import com.galactique.gestionecole.tuition.application.TuitionNotFoundException;
import com.galactique.gestionecole.tuition.application.TuitionPaymentRecorder;
import com.galactique.gestionecole.tuition.application.TuitionValidationException;
import com.galactique.gestionecole.tuition.domain.StudentFeeCharge;
import com.galactique.gestionecole.tuition.domain.TuitionFee;
import com.galactique.gestionecole.tuition.domain.TuitionRepository;

@Component
public class JpaEnrollmentFeeChargeGateway implements EnrollmentFeeChargeGateway {
	private final TuitionRepository tuitionRepository;
	private final StudentRepository studentRepository;
	private final TuitionPaymentRecorder paymentRecorder;
	private final LicenseApplicationService licenseApplicationService;
	private final PaymentScheduleManager schedules;
	private final PaymentScheduleRepository scheduleRepository;
	private final com.galactique.gestionecole.tuition.application.PaymentOrderService paymentOrder;

	public JpaEnrollmentFeeChargeGateway(TuitionRepository tuitionRepository,
		StudentRepository studentRepository, TuitionPaymentRecorder paymentRecorder,
		LicenseApplicationService licenseApplicationService, PaymentScheduleManager schedules, PaymentScheduleRepository scheduleRepository, com.galactique.gestionecole.tuition.application.PaymentOrderService paymentOrder) {
		this.tuitionRepository = tuitionRepository;
		this.studentRepository = studentRepository;
		this.paymentRecorder = paymentRecorder;
		this.licenseApplicationService = licenseApplicationService;
		this.schedules = schedules;
		this.scheduleRepository = scheduleRepository;
		this.paymentOrder = paymentOrder;
	}

	@Override
	@Transactional
	public List<EnrollmentPaymentReceipt> applyFeesAndRecordPayments(Enrollment enrollment,
		List<EnrollmentPaymentInput> payments, List<EnrollmentFinancialSelection> financialSelections, EmployeeActor actor) {
		return applyFees(enrollment, payments, financialSelections, true, null, actor);
	}

	@Override
	@Transactional
	public void applyFeesLeavingBalanceDue(Enrollment enrollment, String deferralApprovalReason, EmployeeActor actor) {
		applyFees(enrollment, List.of(), List.of(), false, deferralApprovalReason, actor);
	}

	@Override
	@Transactional(readOnly = true)
	public java.util.Map<UUID, com.galactique.gestionecole.enrollments.application.EnrollmentPaymentStatus> paymentStatuses(UUID establishmentId, UUID academicYearId) {
		return licenseApplicationService.canAccessFeature(establishmentId, LicenseFeature.TUITION, java.time.Instant.now())
			? scheduleRepository.paymentStatuses(establishmentId, academicYearId) : null;
	}

	private List<EnrollmentPaymentReceipt> applyFees(Enrollment enrollment, List<EnrollmentPaymentInput> payments,
		List<EnrollmentFinancialSelection> financialSelections, boolean paymentRequired, String deferralApprovalReason,
		EmployeeActor actor) {
		// Finances coupées par la plateforme : l'inscription reste possible, sans créance ni versement.
		if (payments.isEmpty() && financialSelections.isEmpty()
			&& !licenseApplicationService.isModuleEnabled(enrollment.establishmentId(), SchoolModule.TUITION)) {
			return List.of();
		}
		scheduleRepository.lockStudent(enrollment.establishmentId(), enrollment.studentId());
		var selections = PaymentScheduleApplicationService.selectionMap(financialSelections);
		List<TuitionFee> fees = tuitionRepository.findFees(enrollment.establishmentId(), enrollment.academicYearId())
			.stream().filter(TuitionFee::enabled)
			.filter(fee -> fee.appliesTo(enrollment.studentId(), enrollment.schoolClassId())).toList();
		if (fees.isEmpty()) {
			if (!payments.isEmpty() || !selections.isEmpty()) { throw new EnrollmentNotFoundException(); }
			return List.of();
		}
		if (!licenseApplicationService.canAccessFeature(enrollment.establishmentId(), LicenseFeature.TUITION,
			java.time.Instant.now())) {
			throw new EnrollmentAccessDeniedException();
		}
		HashSet<UUID> requestedFees = new HashSet<>();
		var feesById = fees.stream().collect(Collectors.toMap(TuitionFee::id, Function.identity()));
		var applicableIds = feesById.keySet();
		for (EnrollmentPaymentInput payment : payments) {
			if (payment == null || payment.feeId() == null || !requestedFees.add(payment.feeId())) {
				throw new EnrollmentPaymentValidationException("Payment fee IDs must be non-null and unique");
			}
			if (!applicableIds.contains(payment.feeId())) { throw new EnrollmentNotFoundException(); }
		}
		if (!applicableIds.containsAll(selections.keySet())) { throw new EnrollmentNotFoundException(); }
		var student = studentRepository.findByIdAndEstablishmentId(
			enrollment.studentId(), enrollment.establishmentId()).orElseThrow();
		for (TuitionFee fee : fees) {
			if (!tuitionRepository.existsCharge(fee.id(), enrollment.studentId())) {
				tuitionRepository.saveCharge(fee, student);
			}
		}
		var chargesByFee = tuitionRepository.findChargesForStudentAndYear(enrollment.establishmentId(),
			enrollment.studentId(), enrollment.academicYearId()).stream()
			.filter(charge -> applicableIds.contains(charge.feeId()))
			.collect(Collectors.toMap(StudentFeeCharge::feeId, Function.identity()));
		List<EnrollmentPaymentReceipt> receipts = new ArrayList<>();
		try {
            for (StudentFeeCharge charge : chargesByFee.values()) {
                var selection = selections.get(charge.feeId());
                if (selection == null && deferralApprovalReason != null) {
                    selection = schedules.deferralApproval(feesById.get(charge.feeId()), enrollment, null, true, deferralApprovalReason);
                }
                schedules.initialize(charge, enrollment, selection, true, actor.username());
            }
            // Recurring plans and discounts change only this new charge's snapshot.
            chargesByFee = tuitionRepository.findChargesForStudentAndYear(enrollment.establishmentId(),
                enrollment.studentId(), enrollment.academicYearId()).stream()
                .filter(charge -> applicableIds.contains(charge.feeId()))
                .collect(Collectors.toMap(StudentFeeCharge::feeId, Function.identity()));
            List<EnrollmentPaymentInput> orderedPayments = payments;
            if (paymentOrder.configuration(enrollment.establishmentId()).enabled()) {
                var orderedCharges = paymentOrder.ordered(new ArrayList<>(chargesByFee.values()));
                var paymentRanks = new java.util.HashMap<UUID,Integer>();
                for(int i=0;i<orderedCharges.size();i++) { paymentRanks.put(orderedCharges.get(i).feeId(),i); }
                orderedPayments = payments.stream().sorted(java.util.Comparator.comparingInt(p -> paymentRanks.get(p.feeId()))).toList();
            }
			for (EnrollmentPaymentInput input : orderedPayments) {
				var charge = chargesByFee.get(input.feeId());
				var selection = selections.get(input.feeId());
				String derogation = selection != null && (selection.overrideMinimum() || selection.approveDeferral()) ? selection.reason() : null;
				var result = paymentRecorder.record(enrollment.establishmentId(), enrollment.studentId(), charge.id(),
					input.amount(), input.paymentMethodCode(), input.reference(), actor.username(),
                        schedules.enrollmentAllocations(enrollment.establishmentId(),enrollment.studentId(),charge.id(),input.amount()), input.description(), derogation);
				var payment = result.payment();
				receipts.add(new EnrollmentPaymentReceipt(payment.id(), input.feeId(), charge.id(), payment.receiptNumber(),
					payment.amount(), payment.currency(), payment.paymentMethodCode(), payment.paymentMethodName(),
					payment.reference(), payment.receivedAt(), payment.recordedBy(), result.totalPaid(), result.balance(), payment.description()));
			}
		} catch (TuitionValidationException exception) {
			throw new EnrollmentPaymentValidationException(exception.getMessage());
		} catch (TuitionNotFoundException exception) {
			throw new EnrollmentNotFoundException();
		} catch (TuitionConflictException exception) {
			throw new EnrollmentPaymentConflictException();
		}
		if (!paymentRequired) {
			return List.copyOf(receipts);
		}
		boolean hasPayment = false;
        boolean hasLegacyFees = false;
        boolean legacyBalanceRemaining = false;
        List<UUID> unpaidFees = new ArrayList<>();
        for (StudentFeeCharge charge : chargesByFee.values()) {
            var paid = tuitionRepository.sumPayments(charge.id());
            hasPayment |= paid.signum() > 0;
            var schedule = scheduleRepository.schedule(enrollment.establishmentId(),enrollment.studentId(),charge.id()).orElseThrow();
            if (schedule.legacy() && charge.amount().signum() > 0) {
                hasLegacyFees = true;
                if (paid.compareTo(charge.amount()) < 0) { legacyBalanceRemaining = true; unpaidFees.add(charge.feeId()); }
            } else if (paid.compareTo(schedule.minimumAtEnrollment()) < 0
                || schedule.minimumAtEnrollment().signum()>0 && scheduleRepository.installments(enrollment.establishmentId(),enrollment.studentId(),charge.id()).stream()
                    .anyMatch(item->item.requiredAtEnrollment() && item.balance().signum()>0)) { unpaidFees.add(charge.feeId()); }
        }
        boolean unmetNewMinimum = chargesByFee.values().stream().anyMatch(charge -> {
            var schedule = scheduleRepository.schedule(enrollment.establishmentId(),enrollment.studentId(),charge.id()).orElseThrow();
            return !schedule.legacy() && (tuitionRepository.sumPayments(charge.id()).compareTo(schedule.minimumAtEnrollment()) < 0
                || schedule.minimumAtEnrollment().signum()>0 && scheduleRepository.installments(enrollment.establishmentId(),enrollment.studentId(),charge.id()).stream()
                    .anyMatch(item->item.requiredAtEnrollment() && item.balance().signum()>0));
        });
        if (hasLegacyFees && (!hasPayment || !enrollment.advanceAccepted() && legacyBalanceRemaining) || unmetNewMinimum) {
            throw new EnrollmentPaymentRequiredException(unpaidFees);
        }
		return List.copyOf(receipts);
	}
}
