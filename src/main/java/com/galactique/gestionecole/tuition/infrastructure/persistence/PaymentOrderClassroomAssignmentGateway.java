package com.galactique.gestionecole.tuition.infrastructure.persistence;

import java.time.Clock;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.galactique.gestionecole.enrollments.application.ClassroomAssignmentPaymentGateway;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.licenses.domain.LicenseFeature;
import com.galactique.gestionecole.tuition.application.PaymentOrderService;
import com.galactique.gestionecole.tuition.domain.PaymentOrder;

/** Applique l'ordre de paiement configuré au rattachement d'élèves inscrits à une salle. */
@Component
public class PaymentOrderClassroomAssignmentGateway implements ClassroomAssignmentPaymentGateway {
	private final PaymentOrderService paymentOrder;
	private final LicenseApplicationService licenses;
	private final Clock clock;

	public PaymentOrderClassroomAssignmentGateway(PaymentOrderService paymentOrder, LicenseApplicationService licenses,
		Clock clock) {
		this.paymentOrder = paymentOrder;
		this.licenses = licenses;
		this.clock = clock;
	}

	@Override
	public Map<UUID, PaymentEligibility> evaluate(UUID establishmentId, UUID academicYearId,
		Collection<UUID> studentIds) {
		if (studentIds.isEmpty()
			|| !licenses.canAccessFeature(establishmentId, LicenseFeature.TUITION, clock.instant())) {
			return Map.of();
		}
		Map<UUID, PaymentEligibility> result = new HashMap<>();
		paymentOrder.classroomAssignmentEligibilities(establishmentId, academicYearId, studentIds)
			.forEach((studentId, eligibility) -> result.put(studentId, toGateway(eligibility)));
		return Map.copyOf(result);
	}

	private static PaymentEligibility toGateway(PaymentOrder.Eligibility eligibility) {
		return new PaymentEligibility(eligibility.enabled(), eligibility.mode().name(), eligibility.priority(),
			eligibility.blocked(), eligibility.blockingFees().stream()
				.map(fee -> new BlockingFee(fee.chargeId(), fee.feeId(), fee.feeTypeId(), fee.name(), fee.priority(),
					fee.remainingDue(), fee.remainingTotal(), fee.currency()))
				.toList());
	}
}
