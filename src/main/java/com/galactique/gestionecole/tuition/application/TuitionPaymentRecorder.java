package com.galactique.gestionecole.tuition.application;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.galactique.gestionecole.tuition.domain.StudentFeeCharge;
import com.galactique.gestionecole.tuition.domain.TuitionPayment;
import com.galactique.gestionecole.tuition.domain.TuitionRepository;

/** Shared recording rules; callers enforce their establishment scope and TUITION entitlement. */
@Service
public class TuitionPaymentRecorder {
	private final TuitionRepository repository;
	private final PaymentScheduleManager schedules;
	private final PaymentOrderService paymentOrder;
	private final com.galactique.gestionecole.tuition.domain.PaymentScheduleRepository scheduleRepository;
	private final org.springframework.context.ApplicationEventPublisher events;
	public TuitionPaymentRecorder(TuitionRepository repository, PaymentScheduleManager schedules, PaymentOrderService paymentOrder, com.galactique.gestionecole.tuition.domain.PaymentScheduleRepository scheduleRepository, org.springframework.context.ApplicationEventPublisher events) { this.repository = repository; this.schedules = schedules; this.paymentOrder = paymentOrder; this.scheduleRepository = scheduleRepository; this.events = events; }

	@Transactional
	public RecordedPayment record(UUID establishmentId, UUID studentId, UUID chargeId, BigDecimal amount,
		String paymentMethodCode, String reference, String recordedBy) {
		return record(establishmentId, studentId, chargeId, amount, paymentMethodCode, reference, recordedBy, java.util.List.of());
	}

	@Transactional
	public RecordedPayment record(UUID establishmentId, UUID studentId, UUID chargeId, BigDecimal amount,
		String paymentMethodCode, String reference, String recordedBy, java.util.List<PaymentScheduleManager.AllocationInput> allocations) {
		return recordInternal(establishmentId, studentId, chargeId, amount, paymentMethodCode, reference, recordedBy, allocations, false, null, null, null);
	}

	/** Conditions d'un versement, lues sans rien inscrire. */
	public record Terms(String feeName, String currency, BigDecimal balance, BigDecimal expectedAmount, boolean partialAllowed, boolean payable,
		java.util.List<com.galactique.gestionecole.tuition.domain.TuitionPaymentMethod> methods) { }

	@Transactional(readOnly = true)
	public Terms terms(UUID establishmentId, UUID studentId, UUID academicYearId, UUID chargeId) {
		var charge = repository.findCharge(chargeId, establishmentId, studentId, academicYearId).orElseThrow(TuitionNotFoundException::new);
		BigDecimal balance = charge.amount().subtract(repository.sumPayments(chargeId));
		var schedule = scheduleRepository.schedule(establishmentId, studentId, chargeId);
		// Sans échéancier enregistré, tout le reste est attendu et un versement partiel est admis.
		BigDecimal expected = schedule.isEmpty() ? balance : schedules.expectedPayment(charge);
		boolean partial = schedule.map(PaymentScheduleManager::acceptsPartialPayment).orElse(true);
		return new Terms(charge.name(), charge.currency(), balance, expected, partial, !paymentOrder.eligibility(charge).blocked(), repository.findPaymentMethods(establishmentId));
	}

	/** Comme {@link #terms}, en réservant l'élève jusqu'à la fin de la transaction appelante. */
	@Transactional
	public Terms lockTerms(UUID establishmentId, UUID studentId, UUID academicYearId, UUID chargeId) {
		scheduleRepository.lockStudent(establishmentId, studentId);
		return terms(establishmentId, studentId, academicYearId, chargeId);
	}

	/** Lève l'erreur que lèverait l'encaissement : ordre des frais ou versement partiel refusé. */
	@Transactional(readOnly = true)
	public void requirePayable(UUID establishmentId, UUID studentId, UUID academicYearId, UUID chargeId, BigDecimal amount) {
		var charge = repository.findCharge(chargeId, establishmentId, studentId, academicYearId).orElseThrow(TuitionNotFoundException::new);
		paymentOrder.validate(charge);
		scheduleRepository.schedule(establishmentId, studentId, chargeId).ifPresent(schedule -> schedules.checkPartialPayment(charge, schedule, amount, null));
	}

	@Transactional
	public RecordedPayment recordCredit(UUID establishmentId, UUID studentId, UUID chargeId, BigDecimal amount,
		String reference, String recordedBy, java.util.List<PaymentScheduleManager.AllocationInput> allocations) {
		return recordInternal(establishmentId, studentId, chargeId, amount, "CREDIT_BALANCE", reference, recordedBy, allocations, true, null, null, null);
	}

    @Transactional
    public RecordedPayment record(UUID school,UUID student,UUID charge,BigDecimal amount,String method,String reference,String actor,
        java.util.List<PaymentScheduleManager.AllocationInput> allocations,String description) {
        return recordInternal(school,student,charge,amount,method,reference,actor,allocations,false,description,null,null);
    }
    /** {@code derogationReason} n'est transmis que par un appelant ayant vérifié le droit de déroger. */
    @Transactional
    public RecordedPayment record(UUID school,UUID student,UUID charge,BigDecimal amount,String method,String reference,String actor,
        java.util.List<PaymentScheduleManager.AllocationInput> allocations,String description,String derogationReason) {
        return recordInternal(school,student,charge,amount,method,reference,actor,allocations,false,description,derogationReason,null);
    }
    /** {@code installmentOrders} désigne les tranches réglées ; {@code null} suit l'ordre des échéances. */
    @Transactional
    public RecordedPayment recordInstallments(UUID school,UUID student,UUID charge,BigDecimal amount,String method,String reference,String actor,
        java.util.List<Integer> installmentOrders,String description,String derogationReason) {
        return recordInternal(school,student,charge,amount,method,reference,actor,java.util.List.of(),false,description,derogationReason,installmentOrders);
    }
    public static String validateDescription(String method,String description) {
        String normalized=description==null || description.isBlank()?null:description.strip();
        if(normalized!=null && normalized.length()>500 || "OTHER".equalsIgnoreCase(method) && normalized==null) {
            throw new PaymentDescriptionRequiredException();
        }
        return normalized;
    }
	private RecordedPayment recordInternal(UUID establishmentId, UUID studentId, UUID chargeId, BigDecimal amount,
		String paymentMethodCode, String reference, String recordedBy, java.util.List<PaymentScheduleManager.AllocationInput> allocations, boolean fromCredit, String description, String derogationReason, java.util.List<Integer> installmentOrders) {
		if (amount == null || amount.signum() <= 0 || amount.scale() > 2) {
			throw new TuitionValidationException("Amount must be positive and have at most two decimal places");
		}
		BigDecimal normalizedAmount = amount.setScale(2, RoundingMode.UNNECESSARY);
		String normalizedMethod = required(paymentMethodCode, "paymentMethodCode", 40).toUpperCase(Locale.ROOT);
		String normalizedDescription = validateDescription(normalizedMethod,description);
		var selectedMethod = (fromCredit ? java.util.List.of(new com.galactique.gestionecole.tuition.domain.TuitionPaymentMethod(null, establishmentId, "CREDIT_BALANCE", "Crédit disponible", true)) : repository.findPaymentMethods(establishmentId)).stream()
			.filter(method -> method.code().equals(normalizedMethod)).findFirst()
			.orElseThrow(() -> new TuitionValidationException("The payment method is not enabled for this establishment"));
		scheduleRepository.lockStudent(establishmentId, studentId);
		StudentFeeCharge charge = repository.findChargeForUpdate(chargeId, establishmentId, studentId)
			.orElseThrow(TuitionNotFoundException::new);
		paymentOrder.validate(charge);
		var schedule = schedules.ensureLegacy(charge, recordedBy);
		BigDecimal paid = repository.sumPayments(chargeId);
		if (normalizedAmount.compareTo(charge.amount().subtract(paid)) > 0) {
			throw new TuitionConflictException();
		}
		var before = scheduleRepository.installments(establishmentId, studentId, chargeId);
		var selection = installmentOrders == null ? null : InstallmentSelection.of(before.stream().filter(item -> item.lifecycle().equals("ACTIVE"))
			.map(item -> new InstallmentSelection.Line(item.id(), item.order(), item.label(), item.balance(), item.dueOn())).toList(), installmentOrders, normalizedAmount);
		boolean outOfOrder = selection != null && selection.outOfOrder();
		if (outOfOrder) {
			if (derogationReason == null || derogationReason.isBlank()) { throw PaymentRuleException.installmentOrderDerogationRequired(); }
			allocations = selection.shares().stream().map(share -> new PaymentScheduleManager.AllocationInput(share.line().id(), share.amount())).toList();
		}
		BigDecimal expected = outOfOrder ? selection.expectedAmount() : schedules.expectedPayment(charge);
		// Un crédit disponible peut toujours être imputé : ce n'est pas un nouveau versement de la famille.
		if (!fromCredit && schedules.checkPartialPayment(charge, schedule, normalizedAmount, expected, derogationReason)) {
			schedules.audit(schedule, "PARTIAL_PAYMENT_DEROGATION", derogationReason, before, before, recordedBy);
		}
		String normalizedReference = reference == null || reference.isBlank() ? null : required(reference, "reference", 120);
		String receiptNumber = String.format(Locale.ROOT, "REC-%08d", repository.nextReceiptNumber());
		TuitionPayment payment;
		try {
			payment = repository.savePayment(charge, receiptNumber, normalizedAmount, normalizedMethod,
				selectedMethod.name(), normalizedReference, recordedBy, normalizedDescription);
		} catch (DataIntegrityViolationException exception) {
			throw new TuitionConflictException();
		}
		schedules.allocate(payment, allocations);
		if (outOfOrder) {
			schedules.audit(schedule, "INSTALLMENT_ORDER_DEROGATION", derogationReason, before,
				scheduleRepository.installments(establishmentId, studentId, chargeId), recordedBy);
		}
		events.publishEvent(new StudentPaymentRecorded(establishmentId, studentId));
		BigDecimal updatedPaid = paid.add(normalizedAmount);
		return new RecordedPayment(payment, charge, updatedPaid, charge.amount().subtract(updatedPaid));
	}

	private String required(String value, String field, int maxLength) {
		if (value == null || value.isBlank() || value.strip().length() > maxLength) {
			throw new TuitionValidationException(field + " is required and must not exceed " + maxLength + " characters");
		}
		return value.strip();
	}

	public record RecordedPayment(TuitionPayment payment, StudentFeeCharge charge, BigDecimal totalPaid, BigDecimal balance) { }
}
