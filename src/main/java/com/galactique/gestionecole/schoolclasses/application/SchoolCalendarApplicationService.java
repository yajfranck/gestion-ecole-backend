package com.galactique.gestionecole.schoolclasses.application;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.employees.application.EmployeeAccessDeniedException;
import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.employees.application.EmployeeApplicationService;
import com.galactique.gestionecole.establishments.domain.Establishment;
import com.galactique.gestionecole.guardians.application.GuardianApplicationService;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.licenses.domain.LicenseFeature;
import com.galactique.gestionecole.schoolclasses.domain.AcademicPeriod;
import com.galactique.gestionecole.schoolclasses.domain.AcademicPeriodRepository;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYear;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYearRepository;
import com.galactique.gestionecole.tuition.application.TuitionFeeTypeProvisioningService;

@Service
public class SchoolCalendarApplicationService {
	private final AcademicYearRepository academicYearRepository;
	private final AcademicPeriodRepository academicPeriodRepository;
	private final EmployeeApplicationService employeeApplicationService;
	private final LicenseApplicationService licenseApplicationService;
	private final GuardianApplicationService guardianApplicationService;
	private final TuitionFeeTypeProvisioningService feeTypeProvisioningService;

	public SchoolCalendarApplicationService(
		AcademicYearRepository academicYearRepository,
		AcademicPeriodRepository academicPeriodRepository,
		EmployeeApplicationService employeeApplicationService,
		LicenseApplicationService licenseApplicationService, GuardianApplicationService guardianApplicationService,
		TuitionFeeTypeProvisioningService feeTypeProvisioningService) {
		this.academicYearRepository = academicYearRepository;
		this.academicPeriodRepository = academicPeriodRepository;
		this.employeeApplicationService = employeeApplicationService;
		this.licenseApplicationService = licenseApplicationService;
		this.guardianApplicationService = guardianApplicationService;
		this.feeTypeProvisioningService = feeTypeProvisioningService;
	}

	@Transactional(readOnly = true)
	public List<AcademicYear> findYears(UUID establishmentId, EmployeeActor actor) {
		boolean linkedGuardian = guardianApplicationService.findChildren(actor.username()).stream()
			.anyMatch(student -> establishmentId.equals(student.establishmentId()));
		if (!linkedGuardian) {
			boolean staffAccess = employeeApplicationService.findEstablishments(actor).stream()
				.anyMatch(establishment -> establishment.enabled() && establishmentId.equals(establishment.id()));
			if (!staffAccess) { throw new AcademicCalendarAccessDeniedException(); }
			requireAccessibleEstablishment(establishmentId, actor);
		}
		return academicYearRepository.findAllByEstablishmentId(establishmentId).stream()
			.filter(AcademicYear::enabled)
			.toList();
	}

	@Transactional
	public AcademicYear createYear(UUID establishmentId, CreateAcademicYearCommand command, EmployeeActor actor) {
		requireAccessibleEstablishment(establishmentId, actor);
		if (academicYearRepository.existsByEstablishmentIdAndName(establishmentId, command.name().strip())) {
			throw new AcademicCalendarConflictException();
		}
		try {
			AcademicYear year = academicYearRepository.save(establishmentId, command.name(), command.startsOn(), command.endsOn());
			feeTypeProvisioningService.provisionDefaults(establishmentId);
			return year;
		} catch (DataIntegrityViolationException exception) {
			throw new AcademicCalendarConflictException();
		}
	}

	@Transactional(readOnly = true)
	public AcademicYear findYear(UUID establishmentId, UUID academicYearId, EmployeeActor actor) {
		requireAccessibleEstablishment(establishmentId, actor);
		return findEnabledYear(academicYearId, establishmentId);
	}

	@Transactional(readOnly = true)
	public AcademicYear findYearForAttendanceHistory(UUID establishmentId, UUID academicYearId, EmployeeActor actor) {
		requireAccessibleEstablishment(establishmentId, actor);
		return academicYearRepository.findByIdAndEstablishmentId(academicYearId, establishmentId)
			.orElseThrow(AcademicCalendarNotFoundException::new);
	}

	@Transactional(readOnly = true)
	public AcademicYear findYearForGuardian(UUID establishmentId, UUID academicYearId) {
		return academicYearRepository.findByIdAndEstablishmentId(academicYearId, establishmentId)
			.orElseThrow(AcademicCalendarNotFoundException::new);
	}

	/** Serializes fee creation and enrollment settlement for the same academic year. */
	@Transactional
	public AcademicYear lockYearForEnrollment(UUID establishmentId, UUID academicYearId, EmployeeActor actor) {
		requireAccessibleEstablishment(establishmentId, actor);
		return academicYearRepository.findForUpdate(academicYearId, establishmentId)
			.orElseThrow(AcademicCalendarNotFoundException::new);
	}

	@Transactional
	public AcademicYear updateYear(UUID establishmentId, UUID academicYearId,
		UpdateAcademicYearCommand command, EmployeeActor actor) {
		requireAccessibleEstablishment(establishmentId, actor);
		AcademicYear current = findEnabledYear(academicYearId, establishmentId);
		String name = command.name() == null ? current.name() : command.name().strip();
		LocalDate startsOn = command.startsOn() == null ? current.startsOn() : command.startsOn();
		LocalDate endsOn = command.endsOn() == null ? current.endsOn() : command.endsOn();
		if (academicYearRepository.existsByEstablishmentIdAndNameNot(establishmentId, name, academicYearId)) {
			throw new AcademicCalendarConflictException();
		}
		for (AcademicPeriod period : academicPeriodRepository.findAllByAcademicYearId(academicYearId)) {
			if (period.enabled() && !isWithin(period.startsOn(), period.endsOn(), startsOn, endsOn)) {
				throw new IllegalArgumentException("Academic year dates must contain all active periods");
			}
		}
		try {
			return academicYearRepository.update(academicYearId, establishmentId, name, startsOn, endsOn);
		} catch (DataIntegrityViolationException exception) {
			throw new AcademicCalendarConflictException();
		}
	}

	@Transactional
	public void disableYear(UUID establishmentId, UUID academicYearId, EmployeeActor actor) {
		requireAccessibleEstablishment(establishmentId, actor);
		findEnabledYear(academicYearId, establishmentId);
		academicYearRepository.disable(academicYearId, establishmentId);
	}

	@Transactional(readOnly = true)
	public List<AcademicPeriod> findPeriods(UUID establishmentId, UUID academicYearId, EmployeeActor actor) {
		requireAccessibleEstablishment(establishmentId, actor);
		findEnabledYear(academicYearId, establishmentId);
		return academicPeriodRepository.findAllByAcademicYearId(academicYearId).stream()
			.filter(AcademicPeriod::enabled)
			.toList();
	}

	@Transactional
	public AcademicPeriod createPeriod(UUID establishmentId, UUID academicYearId,
		CreateAcademicPeriodCommand command, EmployeeActor actor) {
		requireAccessibleEstablishment(establishmentId, actor);
		AcademicYear academicYear = findEnabledYear(academicYearId, establishmentId);
		validatePeriodDates(command.startsOn(), command.endsOn(), academicYear, academicYearId, null);
		if (academicPeriodRepository.existsByAcademicYearIdAndName(academicYearId, command.name().strip())) {
			throw new AcademicCalendarConflictException();
		}
		try {
			return academicPeriodRepository.save(academicYearId, command.name(), command.startsOn(), command.endsOn());
		} catch (DataIntegrityViolationException exception) {
			throw new AcademicCalendarConflictException();
		}
	}

	@Transactional
	public AcademicPeriod updatePeriod(UUID establishmentId, UUID academicYearId, UUID periodId,
		UpdateAcademicPeriodCommand command, EmployeeActor actor) {
		requireAccessibleEstablishment(establishmentId, actor);
		AcademicYear academicYear = findEnabledYear(academicYearId, establishmentId);
		AcademicPeriod current = academicPeriodRepository.findByIdAndAcademicYearId(periodId, academicYearId)
			.filter(AcademicPeriod::enabled)
			.orElseThrow(AcademicCalendarNotFoundException::new);
		String name = command.name() == null ? current.name() : command.name().strip();
		LocalDate startsOn = command.startsOn() == null ? current.startsOn() : command.startsOn();
		LocalDate endsOn = command.endsOn() == null ? current.endsOn() : command.endsOn();
		validatePeriodDates(startsOn, endsOn, academicYear, academicYearId, periodId);
		if (academicPeriodRepository.existsByAcademicYearIdAndNameNot(academicYearId, name, periodId)) {
			throw new AcademicCalendarConflictException();
		}
		try {
			return academicPeriodRepository.update(periodId, academicYearId, name, startsOn, endsOn);
		} catch (DataIntegrityViolationException exception) {
			throw new AcademicCalendarConflictException();
		}
	}

	@Transactional
	public void disablePeriod(UUID establishmentId, UUID academicYearId, UUID periodId, EmployeeActor actor) {
		requireAccessibleEstablishment(establishmentId, actor);
		findEnabledYear(academicYearId, establishmentId);
		academicPeriodRepository.findByIdAndAcademicYearId(periodId, academicYearId)
			.filter(AcademicPeriod::enabled)
			.orElseThrow(AcademicCalendarNotFoundException::new);
		academicPeriodRepository.disable(periodId, academicYearId);
	}

	private AcademicYear findEnabledYear(UUID academicYearId, UUID establishmentId) {
		return academicYearRepository.findByIdAndEstablishmentId(academicYearId, establishmentId)
			.filter(AcademicYear::enabled)
			.orElseThrow(AcademicCalendarNotFoundException::new);
	}

	private void validatePeriodDates(LocalDate startsOn, LocalDate endsOn, AcademicYear year,
		UUID academicYearId, UUID excludedPeriodId) {
		if (startsOn == null || endsOn == null || !isWithin(startsOn, endsOn, year.startsOn(), year.endsOn())) {
			throw new IllegalArgumentException("Academic period dates must be within its academic year");
		}
		for (AcademicPeriod existing : academicPeriodRepository.findAllByAcademicYearId(academicYearId)) {
			if (!existing.enabled() || existing.id().equals(excludedPeriodId)) {
				continue;
			}
			boolean overlaps = !endsOn.isBefore(existing.startsOn()) && !startsOn.isAfter(existing.endsOn());
			if (overlaps) {
				throw new AcademicCalendarConflictException();
			}
		}
	}

	private boolean isWithin(LocalDate start, LocalDate end, LocalDate outerStart, LocalDate outerEnd) {
		return !end.isBefore(start) && !start.isBefore(outerStart) && !end.isAfter(outerEnd);
	}

	private Establishment requireAccessibleEstablishment(UUID establishmentId, EmployeeActor actor) {
		if (!licenseApplicationService.canAccessFeature(establishmentId, LicenseFeature.SCHOOL_MANAGEMENT,
			java.time.Instant.now())) {
			throw new AcademicCalendarAccessDeniedException();
		}
		List<Establishment> establishments;
		try {
			establishments = employeeApplicationService.findEstablishments(actor);
		} catch (EmployeeAccessDeniedException exception) {
			throw new AcademicCalendarAccessDeniedException();
		}
		return establishments.stream()
			.filter(Establishment::enabled)
			.filter(establishment -> establishment.id().equals(establishmentId))
			.findFirst()
			.orElseThrow(AcademicCalendarNotFoundException::new);
	}
}
