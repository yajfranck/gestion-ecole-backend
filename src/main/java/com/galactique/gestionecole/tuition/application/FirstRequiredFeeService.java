package com.galactique.gestionecole.tuition.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.enrollments.domain.Enrollment;
import com.galactique.gestionecole.enrollments.domain.EnrollmentRepository;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.modules.domain.SchoolModule;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYear;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYearRepository;
import com.galactique.gestionecole.tuition.domain.DefaultTuitionFeeType;
import com.galactique.gestionecole.tuition.domain.PaymentOrder;
import com.galactique.gestionecole.tuition.domain.PaymentScheduleRepository;
import com.galactique.gestionecole.tuition.domain.PaymentScheduleRepository.Installment;
import com.galactique.gestionecole.tuition.domain.StudentFeeCharge;
import com.galactique.gestionecole.tuition.domain.TuitionFee;
import com.galactique.gestionecole.tuition.domain.TuitionRepository;

/** Premier frais que doit régler un élève, selon le rang des types de frais de l'école. Ne modifie rien. */
@Service
public class FirstRequiredFeeService {
	/** {@code enrollmentRequired} : seule la préinscription s'encaisse avant l'inscription en classe. */
	public record RequiredFee(UUID academicYearId, String academicYearName, UUID feeTypeId, String feeTypeName, String name,
		BigDecimal amount, BigDecimal balance, String currency, boolean enrollmentRequired, boolean settled) { }

	private final PaymentOrderService orders;
	private final TuitionRepository tuition;
	private final PaymentScheduleRepository schedules;
	private final PaymentScheduleManager manager;
	private final AcademicYearRepository years;
	private final EnrollmentRepository enrollments;
	private final LicenseApplicationService licenses;
	private final Clock clock;

	public FirstRequiredFeeService(PaymentOrderService orders, TuitionRepository tuition, PaymentScheduleRepository schedules,
		PaymentScheduleManager manager, AcademicYearRepository years, EnrollmentRepository enrollments,
		LicenseApplicationService licenses, Clock clock) {
		this.orders = orders;
		this.tuition = tuition;
		this.schedules = schedules;
		this.manager = manager;
		this.years = years;
		this.enrollments = enrollments;
		this.licenses = licenses;
		this.clock = clock;
	}

	/**
	 * Premier frais de chaque année scolaire non terminée ; vide si l'école ne demande rien à cet élève.
	 * {@code schoolClassId} : classe envisagée, remplacée par celle de l'inscription si elle existe.
	 */
	@Transactional(readOnly = true)
	public List<RequiredFee> find(UUID establishmentId, UUID studentId, UUID schoolClassId) {
		if (!licenses.canUseModule(establishmentId, SchoolModule.TUITION, clock.instant())) {
			return List.of();
		}
		var order = orders.configuration(establishmentId);
		LocalDate today = manager.today(establishmentId);
		List<RequiredFee> result = new ArrayList<>();
		years.findAllByEstablishmentId(establishmentId).stream().filter(year -> year.enabled() && !year.endsOn().isBefore(today))
			.sorted(Comparator.comparing(AcademicYear::startsOn))
			.forEach(year -> result.addAll(find(order, year, studentId, schoolClassId, today)));
		return List.copyOf(result);
	}

	/** Rien à régler, ou premier frais réglé pour l'une des années proposées. */
	public static boolean satisfied(List<RequiredFee> fees) {
		return fees.isEmpty() || fees.stream().collect(Collectors.groupingBy(RequiredFee::academicYearId)).values().stream()
			.anyMatch(year -> year.stream().allMatch(RequiredFee::settled));
	}

	private List<RequiredFee> find(PaymentOrder.Configuration order, AcademicYear year, UUID studentId, UUID schoolClassId, LocalDate today) {
		UUID school = year.establishmentId();
		Optional<Enrollment> enrollment = enrollments.findByEstablishmentIdAndAcademicYearIdAndStudentId(school, year.id(), studentId)
			.filter(Enrollment::active);
		UUID classId = enrollment.map(Enrollment::schoolClassId).orElse(schoolClassId);
		var fees = tuition.findFees(school, year.id()).stream().filter(fee -> fee.feeTypeId() != null
			&& !DefaultTuitionFeeType.OTHER.code().equals(fee.feeTypeCode())).toList();
		var charges = tuition.findChargesForStudentAndYear(school, studentId, year.id()).stream()
			.collect(Collectors.toMap(StudentFeeCharge::feeId, charge -> charge, (first, second) -> first));
		boolean blockingOnly = order.enabled() && order.feeTypes().stream().anyMatch(PaymentOrder.Type::blocking);
		for (var type : order.feeTypes().stream().filter(item -> !blockingOnly || item.blocking())
			.sorted(Comparator.comparingInt(PaymentOrder.Type::priority).thenComparing(PaymentOrder.Type::feeTypeId)).toList()) {
			var ofType = fees.stream().filter(fee -> type.feeTypeId().equals(fee.feeTypeId())).toList();
			// Les créances déjà ouvertes priment sur la grille : ce sont elles que la famille règle.
			List<RequiredFee> required = new ArrayList<>();
			for (TuitionFee fee : ofType) {
				var charge = charges.get(fee.id());
				if (charge != null && !lifecycle(charge).equals("CANCELLED")) {
					BigDecimal balance = charge.amount().subtract(tuition.sumPayments(charge.id())).max(BigDecimal.ZERO);
					required.add(required(year, fee, charge.amount(), balance, false, settled(order, charge, balance, today)));
				}
			}
			if (required.isEmpty()) {
				boolean enroll = enrollment.isEmpty() && !DefaultTuitionFeeType.PRE_REGISTRATION.code().equals(code(ofType));
				ofType.stream().filter(fee -> fee.enabled() && fee.appliesTo(studentId, classId))
					.forEach(fee -> required.add(required(year, fee, fee.amount(), fee.amount(), enroll, false)));
			}
			if (!required.isEmpty()) {
				return required;
			}
		}
		return List.of();
	}

	/** En paiement intégral, tout le frais est dû ; sinon la première tranche et celles déjà exigibles suffisent. */
	private boolean settled(PaymentOrder.Configuration order, StudentFeeCharge charge, BigDecimal balance, LocalDate today) {
		if (balance.signum() == 0) {
			return true;
		}
		if (order.enabled() && order.mode() == PaymentOrder.Mode.FULL_PAYMENT) {
			return false;
		}
		var installments = schedules.installments(charge.establishmentId(), charge.studentId(), charge.id()).stream()
			.filter(item -> item.lifecycle().equals("ACTIVE"))
			.sorted(Comparator.comparing(Installment::dueOn, Comparator.nullsLast(Comparator.naturalOrder())).thenComparingInt(Installment::order))
			.toList();
		return !installments.isEmpty() && installments.getFirst().balance().signum() <= 0 && installments.stream()
			.filter(item -> item.requiredAtEnrollment() || item.dueOn() != null && !item.dueOn().isAfter(today))
			.allMatch(item -> item.balance().signum() <= 0);
	}

	private String lifecycle(StudentFeeCharge charge) {
		return schedules.schedule(charge.establishmentId(), charge.studentId(), charge.id())
			.map(PaymentScheduleRepository.Schedule::lifecycle).orElse("ACTIVE");
	}

	private static String code(List<TuitionFee> fees) {
		return fees.isEmpty() ? null : fees.getFirst().feeTypeCode();
	}

	private static RequiredFee required(AcademicYear year, TuitionFee fee, BigDecimal amount, BigDecimal balance, boolean enroll, boolean settled) {
		return new RequiredFee(year.id(), year.name(), fee.feeTypeId(), fee.feeTypeName(), fee.name(), amount, balance, fee.currency(), enroll, settled);
	}
}
