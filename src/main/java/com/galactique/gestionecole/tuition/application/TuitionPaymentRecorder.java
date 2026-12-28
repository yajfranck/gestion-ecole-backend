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
		return recordInternal(establishmentId, studentId, chargeId, amount, paymentMethodCode, reference, recordedBy, allocations, false, null, null);
	}

	@Transactional
	public RecordedPayment recordCredit(UUID establishmentId, UUID studentId, UUID chargeId, BigDecimal amount,
		String reference, String recordedBy, java.util.List<PaymentScheduleManager.AllocationInput> allocations) {
		return recordInternal(establishmentId, studentId, chargeId, amount, "CREDIT_BALANCE", reference, recordedBy, allocations, true, null, null);
	}

    @Transactional
    public RecordedPayment record(UUID school,UUID student,UUID charge,BigDecimal amount,String method,String reference,String actor,
        java.util.List<PaymentScheduleManager.AllocationInput> allocations,String description) {
        return recordInternal(school,student,charge,amount,method,reference,actor,allocations,false,description,null);
    }
    /** {@code derogationReason} n'est transmis que par un appelant ayant vérifié le droit de déroger. */
    @Transactional
    public RecordedPayment record(UUID school,UUID student,UUID charge,BigDecimal amount,String method,String reference,String actor,
        java.util.List<PaymentScheduleManager.AllocationInput> allocations,String description,String derogationReason) {
        return recordInternal(school,student,charge,amount,method,reference,actor,allocations,false,description,derogationReason);
    }
    public static String validateDescription(String method,String description) {
        String normalized=description==null || description.isBlank()?null:description.strip();
        if(normalized!=null && normalized.length()>500 || "OTHER".equalsIgnoreCase(method) && normalized==null) {
            throw new PaymentDescriptionRequiredException();
        }
        return normalized;
    }
	private RecordedPayment recordInternal(UUID establishmentId, UUID studentId, UUID chargeId, BigDecimal amount,
		String paymentMethodCode, String reference, String recordedBy, java.util.List<PaymentScheduleManager.AllocationInput> allocations, boolean fromCredit, String description, String derogationReason) {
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
		// Un crédit disponible peut toujours être imputé : ce n'est pas un nouveau versement de la famille.
		if (!fromCredit && schedules.checkPartialPayment(charge, schedule, normalizedAmount, derogationReason)) {
			var installments = scheduleRepository.installments(establishmentId, studentId, chargeId);
			schedules.audit(schedule, "PARTIAL_PAYMENT_DEROGATION", derogationReason, installments, installments, recordedBy);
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
