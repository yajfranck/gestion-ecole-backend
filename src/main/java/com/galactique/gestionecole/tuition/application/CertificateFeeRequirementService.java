package com.galactique.gestionecole.tuition.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.licenses.domain.LicenseFeature;
import com.galactique.gestionecole.tuition.domain.PaymentScheduleRepository;
import com.galactique.gestionecole.tuition.domain.StudentFeeCharge;
import com.galactique.gestionecole.tuition.domain.TuitionFee;
import com.galactique.gestionecole.tuition.domain.TuitionFeeType;
import com.galactique.gestionecole.tuition.domain.TuitionRepository;

/** Frais à solder avant la délivrance du certificat de scolarité. */
@Service
public class CertificateFeeRequirementService {
	private final TuitionRepository tuition;
	private final PaymentScheduleRepository schedules;
	private final LicenseApplicationService licenses;
	private final Clock clock;

	public CertificateFeeRequirementService(TuitionRepository tuition, PaymentScheduleRepository schedules,
		LicenseApplicationService licenses, Clock clock) {
		this.tuition = tuition;
		this.schedules = schedules;
		this.licenses = licenses;
		this.clock = clock;
	}

	/**
	 * Libellés des types exigés que l’élève n’a pas soldés pour l’année ; vide si le certificat peut être délivré.
	 * Une créance annulée ou exonérée ne bloque pas. Sans licence de gestion des frais, rien n’est exigé.
	 */
	@Transactional(readOnly = true)
	public List<String> unpaidFeeTypes(UUID establishmentId, UUID academicYearId, UUID studentId, UUID schoolClassId) {
		if (!licenses.canAccessFeature(establishmentId, LicenseFeature.TUITION, clock.instant())) {
			return List.of();
		}
		List<TuitionFeeType> required = tuition.findFeeTypes(establishmentId).stream()
			.filter(TuitionFeeType::certificateRequired).toList();
		if (required.isEmpty()) {
			return List.of();
		}
		var charges = tuition.findChargesForStudentAndYear(establishmentId, studentId, academicYearId);
		var chargeIds = charges.stream().map(StudentFeeCharge::id).toList();
		var chargedFees = new HashSet<>(charges.stream().map(StudentFeeCharge::feeId).toList());
		var typeByFee = tuition.findFeeTypeIds(chargedFees);
		var lifecycles = schedules.lifecycleByCharge(establishmentId, chargeIds);
		var payments = schedules.paidByCharge(establishmentId, chargeIds);
		Set<UUID> unpaid = new HashSet<>();
		for (var charge : charges) {
			// Une créance historique sans échéancier est active.
			boolean active = "ACTIVE".equals(lifecycles.getOrDefault(charge.id(), "ACTIVE"));
			if (active && charge.amount().compareTo(payments.getOrDefault(charge.id(), BigDecimal.ZERO)) > 0) {
				unpaid.add(typeByFee.get(charge.feeId()));
			}
		}
		// Un frais défini après l’inscription est dû même s’il n’a pas encore été appliqué à l’élève.
		tuition.findFees(establishmentId, academicYearId).stream().filter(TuitionFee::enabled)
			.filter(fee -> !chargedFees.contains(fee.id()) && fee.amount().signum() > 0
				&& fee.appliesTo(studentId, schoolClassId))
			.forEach(fee -> unpaid.add(fee.feeTypeId()));
		return required.stream().filter(type -> unpaid.contains(type.id())).map(TuitionFeeType::name).toList();
	}
}
