package com.galactique.gestionecole.tuition.infrastructure.persistence;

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
import com.galactique.gestionecole.enrollments.application.EnrollmentPaymentValidationException;
import com.galactique.gestionecole.enrollments.domain.Enrollment;
import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.licenses.domain.LicenseFeature;
import com.galactique.gestionecole.modules.domain.SchoolModule;
import com.galactique.gestionecole.students.domain.StudentRepository;
import com.galactique.gestionecole.tuition.application.TuitionConflictException;
import com.galactique.gestionecole.tuition.application.TuitionNotFoundException;
import com.galactique.gestionecole.tuition.application.TuitionValidationException;
import com.galactique.gestionecole.tuition.domain.StudentFeeCharge;
import com.galactique.gestionecole.tuition.domain.TuitionFee;
import com.galactique.gestionecole.tuition.domain.TuitionRepository;

@Component
public class JpaEnrollmentFeeChargeGateway implements EnrollmentFeeChargeGateway {
	private final TuitionRepository tuitionRepository;
	private final StudentRepository studentRepository;
	private final LicenseApplicationService licenseApplicationService;
	private final PaymentScheduleManager schedules;
	private final PaymentScheduleRepository scheduleRepository;

	public JpaEnrollmentFeeChargeGateway(TuitionRepository tuitionRepository,
		StudentRepository studentRepository,
		LicenseApplicationService licenseApplicationService, PaymentScheduleManager schedules, PaymentScheduleRepository scheduleRepository) {
		this.tuitionRepository = tuitionRepository;
		this.studentRepository = studentRepository;
		this.licenseApplicationService = licenseApplicationService;
		this.schedules = schedules;
		this.scheduleRepository = scheduleRepository;
	}

	@Override
	@Transactional(readOnly = true)
	public java.util.Map<UUID, com.galactique.gestionecole.enrollments.application.EnrollmentPaymentStatus> paymentStatuses(UUID establishmentId, UUID academicYearId) {
		return licenseApplicationService.canAccessFeature(establishmentId, LicenseFeature.TUITION, java.time.Instant.now())
			? scheduleRepository.paymentStatuses(establishmentId, academicYearId) : null;
	}

	@Override
	@Transactional
	public void applyFees(Enrollment enrollment, List<EnrollmentFinancialSelection> financialSelections,
		String deferralApprovalReason, EmployeeActor actor) {
		// Finances coupées par la plateforme : l'inscription reste possible, sans créance.
		if (financialSelections.isEmpty()
			&& !licenseApplicationService.isModuleEnabled(enrollment.establishmentId(), SchoolModule.TUITION)) {
			return;
		}
		scheduleRepository.lockStudent(enrollment.establishmentId(), enrollment.studentId());
		schedules.releaseOtherClasses(enrollment.establishmentId(), enrollment.academicYearId(), enrollment.studentId(), enrollment.schoolClassId());
		var selections = PaymentScheduleApplicationService.selectionMap(financialSelections);
		var feesById = tuitionRepository.findFees(enrollment.establishmentId(), enrollment.academicYearId())
			.stream().filter(TuitionFee::enabled)
			.filter(fee -> fee.appliesTo(enrollment.studentId(), enrollment.schoolClassId()))
			.collect(Collectors.toMap(TuitionFee::id, Function.identity()));
		if (!feesById.keySet().containsAll(selections.keySet())) { throw new EnrollmentNotFoundException(); }
		if (feesById.isEmpty()) { return; }
		if (!licenseApplicationService.canAccessFeature(enrollment.establishmentId(), LicenseFeature.TUITION,
			java.time.Instant.now())) {
			throw new EnrollmentAccessDeniedException();
		}
		var student = studentRepository.findByIdAndEstablishmentId(
			enrollment.studentId(), enrollment.establishmentId()).orElseThrow();
		for (TuitionFee fee : feesById.values()) {
			if (!tuitionRepository.existsCharge(fee.id(), enrollment.studentId())) {
				tuitionRepository.saveCharge(fee, student);
			}
		}
		try {
			for (StudentFeeCharge charge : tuitionRepository.findChargesForStudentAndYear(enrollment.establishmentId(),
				enrollment.studentId(), enrollment.academicYearId())) {
				var fee = feesById.get(charge.feeId());
				if (fee == null) { continue; }
				var selection = selections.get(charge.feeId());
				if (selection == null && deferralApprovalReason != null) {
					selection = schedules.deferralApproval(fee, enrollment, null, true, deferralApprovalReason);
				}
				schedules.initialize(charge, enrollment, selection, true, actor.username());
			}
		} catch (TuitionValidationException exception) {
			throw new EnrollmentPaymentValidationException(exception.getMessage());
		} catch (TuitionNotFoundException exception) {
			throw new EnrollmentNotFoundException();
		} catch (TuitionConflictException exception) {
			throw new EnrollmentPaymentConflictException();
		}
	}
}
