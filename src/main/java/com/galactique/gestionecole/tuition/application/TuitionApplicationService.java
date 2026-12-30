package com.galactique.gestionecole.tuition.application;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.shared.ResultPage;
import com.galactique.gestionecole.employees.application.EmployeeAccessDeniedException;
import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.employees.application.EmployeeApplicationService;
import com.galactique.gestionecole.enrollments.application.EnrollmentAccessDeniedException;
import com.galactique.gestionecole.enrollments.application.EnrollmentApplicationService;
import com.galactique.gestionecole.enrollments.application.EnrollmentNotFoundException;
import com.galactique.gestionecole.enrollments.domain.Enrollment;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.licenses.domain.LicenseFeature;
import com.galactique.gestionecole.schoolclasses.application.AcademicCalendarAccessDeniedException;
import com.galactique.gestionecole.schoolclasses.application.AcademicCalendarNotFoundException;
import com.galactique.gestionecole.schoolclasses.application.SchoolCalendarApplicationService;
import com.galactique.gestionecole.schoolclasses.application.SchoolCatalogAccessDeniedException;
import com.galactique.gestionecole.schoolclasses.application.SchoolCatalogApplicationService;
import com.galactique.gestionecole.schoolclasses.application.SchoolCatalogNotFoundException;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYear;
import com.galactique.gestionecole.schoolclasses.domain.SchoolClass;
import com.galactique.gestionecole.students.application.StudentAccessDeniedException;
import com.galactique.gestionecole.students.application.StudentApplicationService;
import com.galactique.gestionecole.students.application.StudentNotFoundException;
import com.galactique.gestionecole.students.domain.Student;
import com.galactique.gestionecole.tuition.domain.OutstandingChargeRepository;
import com.galactique.gestionecole.tuition.domain.PaymentHistoryRepository;
import com.galactique.gestionecole.tuition.domain.StudentFeeCharge;
import com.galactique.gestionecole.tuition.domain.DefaultTuitionFeeType;
import com.galactique.gestionecole.tuition.domain.TuitionFee;
import com.galactique.gestionecole.tuition.domain.TuitionFeeDraft;
import com.galactique.gestionecole.tuition.domain.TuitionFeeType;
import com.galactique.gestionecole.tuition.domain.TuitionFeeTypeDraft;
import com.galactique.gestionecole.tuition.domain.TuitionPayment;
import com.galactique.gestionecole.tuition.domain.TuitionPaymentMethod;
import com.galactique.gestionecole.tuition.domain.TuitionRepository;

@Service
public class TuitionApplicationService {
	private static final int MAX_OUTSTANDING_PAGE_SIZE = 100;
	private final OutstandingChargeRepository outstandingCharges;
	private final PaymentHistoryRepository paymentHistory;
    private final PaymentOrderService paymentOrder;
    private final com.galactique.gestionecole.establishments.domain.EstablishmentRepository establishments;
	private final TuitionRepository tuitionRepository;
	private final EmployeeApplicationService employeeApplicationService;
	private final StudentApplicationService studentApplicationService;
	private final SchoolCalendarApplicationService schoolCalendarApplicationService;
	private final SchoolCatalogApplicationService schoolCatalogApplicationService;
	private final EnrollmentApplicationService enrollmentApplicationService;
	private final LicenseApplicationService licenseApplicationService;
	private final TuitionPaymentRecorder paymentRecorder;
	private final PaymentScheduleManager paymentSchedules;
	private final com.galactique.gestionecole.tuition.domain.PaymentScheduleRepository scheduleRepository;

	public TuitionApplicationService(TuitionRepository tuitionRepository,
		EmployeeApplicationService employeeApplicationService,
		StudentApplicationService studentApplicationService,
		SchoolCalendarApplicationService schoolCalendarApplicationService,
		SchoolCatalogApplicationService schoolCatalogApplicationService,
		EnrollmentApplicationService enrollmentApplicationService,
		LicenseApplicationService licenseApplicationService, TuitionPaymentRecorder paymentRecorder,
		PaymentScheduleManager paymentSchedules, com.galactique.gestionecole.tuition.domain.PaymentScheduleRepository scheduleRepository, PaymentOrderService paymentOrder, com.galactique.gestionecole.establishments.domain.EstablishmentRepository establishments, OutstandingChargeRepository outstandingCharges, PaymentHistoryRepository paymentHistory) {
		this.paymentHistory = paymentHistory;
		this.tuitionRepository = tuitionRepository;
		this.employeeApplicationService = employeeApplicationService;
		this.studentApplicationService = studentApplicationService;
		this.schoolCalendarApplicationService = schoolCalendarApplicationService;
		this.schoolCatalogApplicationService = schoolCatalogApplicationService;
		this.enrollmentApplicationService = enrollmentApplicationService;
		this.licenseApplicationService = licenseApplicationService;
		this.paymentRecorder = paymentRecorder;
		this.paymentSchedules = paymentSchedules;
		this.scheduleRepository = scheduleRepository;
        this.paymentOrder = paymentOrder;
        this.establishments = establishments;
		this.outstandingCharges = outstandingCharges;
	}

	@Transactional(readOnly = true)
	public List<TuitionFee> findFees(UUID establishmentId, UUID academicYearId, EmployeeActor actor) {
		validateYear(establishmentId, academicYearId, actor);
		var fees = tuitionRepository.findFees(establishmentId, academicYearId);
        var config = paymentOrder.configuration(establishmentId);
        return config.enabled() ? fees.stream().sorted(java.util.Comparator.comparingInt(f -> paymentOrder.priority(config, f.feeTypeId()))).toList() : fees;
	}

	@Transactional
	public FeeCreationResult createFee(UUID establishmentId, UUID academicYearId,
		CreateTuitionFeeCommand command, EmployeeActor actor) {
		var year = validateYear(establishmentId, academicYearId, actor);
		try {
			year = schoolCalendarApplicationService.lockYearForEnrollment(establishmentId, academicYearId, actor);
		} catch (AcademicCalendarNotFoundException exception) {
			throw new TuitionNotFoundException();
		} catch (AcademicCalendarAccessDeniedException exception) {
			throw new TuitionAccessDeniedException();
		}
		String normalizedName = required(command.name(), "name", 120);
		String normalizedDescription = command.description() == null || command.description().isBlank() ? null : required(command.description(), "description", 500);
		BigDecimal normalizedAmount = normalizeAmount(command.amount());
		String normalizedCurrency = normalizeCurrency(command.currency());
		var feeType = tuitionRepository.findFeeTypeForUpdate(command.feeTypeId(), establishmentId)
			.filter(TuitionFeeType::enabled).orElseThrow(TuitionNotFoundException::new);
		// Plusieurs frais distincts partagent le type « Autres » : seule la description les identifie.
		if (DefaultTuitionFeeType.OTHER.code().equals(feeType.code()) && normalizedDescription == null) {
			throw new FeeDescriptionRequiredException();
		}
		List<UUID> schoolClassIds = resolveSchoolClassIds(command);
		if (command.dueDate() == null || command.dueDate().isBefore(year.startsOn())
			|| command.dueDate().isAfter(year.endsOn())
			|| (!schoolClassIds.isEmpty() && command.studentId() != null)) {
			throw new TuitionValidationException("Due date must be within the academic year and a fee cannot target both classes and a student");
		}
		try {
			if (!schoolClassIds.isEmpty() && !findClassIds(establishmentId, actor).containsAll(schoolClassIds)) {
				throw new TuitionNotFoundException();
			}
			if (command.studentId() != null) {
				studentApplicationService.findById(establishmentId, command.studentId(), actor);
			}
		} catch (SchoolCatalogNotFoundException | StudentNotFoundException exception) {
			throw new TuitionNotFoundException();
		} catch (SchoolCatalogAccessDeniedException | StudentAccessDeniedException exception) {
			throw new TuitionAccessDeniedException();
		}

		TuitionFee fee;
		try {
			fee = tuitionRepository.saveFee(new TuitionFeeDraft(establishmentId, academicYearId,
				feeType.id(), feeType.code(), feeType.name(), normalizedName, normalizedAmount, normalizedCurrency, command.dueDate(),
				schoolClassIds, command.studentId(), normalizedDescription));
		} catch (DataIntegrityViolationException exception) {
			throw new TuitionConflictException();
		}
        if (command.paymentTerms() != null) {
            paymentSchedules.createFeePlan(fee, command.paymentTerms(), actor.username());
        }
		int createdCharges = applyFeeToCurrentEnrollments(fee, command.deferralApprovalReason(), actor);
		if (command.studentId() != null && createdCharges == 0) {
			throw new TuitionValidationException("The selected student must have an active enrollment in this academic year");
		}
		return new FeeCreationResult(fee, createdCharges);
	}

	@Transactional(readOnly = true)
	public java.util.Set<UUID> findBilledFeeIds(UUID establishmentId, UUID academicYearId, EmployeeActor actor) {
		validateYear(establishmentId, academicYearId, actor);
		return tuitionRepository.findBilledFeeIds(establishmentId, academicYearId);
	}

	/**
	 * Modifie un frais. Dès qu'un élève le doit, seuls le nom, la description et l'ajout de classes restent possibles ;
	 * les créances et reçus existants gardent le nom sous lequel ils ont été émis.
	 */
	@Transactional
	public FeeCreationResult updateFee(UUID establishmentId, UUID academicYearId, UUID feeId,
		UpdateTuitionFeeCommand command, EmployeeActor actor) {
		validateYear(establishmentId, academicYearId, actor);
		if (command.paymentTerms() != null && command.removePaymentTerms()) {
			throw new TuitionValidationException("Provide either paymentTerms or removePaymentTerms");
		}
		// Même ordre de verrous que la création d'un modèle : établissement, puis année.
		establishments.findByIdForUpdate(establishmentId).orElseThrow(TuitionNotFoundException::new);
		AcademicYear year;
		java.util.Set<UUID> activeClassIds;
		try {
			// Même verrou que l'inscription : aucune créance ne naît pendant que le tarif change.
			year = schoolCalendarApplicationService.lockYearForEnrollment(establishmentId, academicYearId, actor);
			activeClassIds = findClassIds(establishmentId, actor);
		} catch (AcademicCalendarNotFoundException | SchoolCatalogNotFoundException exception) {
			throw new TuitionNotFoundException();
		} catch (AcademicCalendarAccessDeniedException | SchoolCatalogAccessDeniedException exception) {
			throw new TuitionAccessDeniedException();
		}
		TuitionFee fee = tuitionRepository.findFee(feeId, establishmentId, academicYearId)
			.filter(TuitionFee::enabled).orElseThrow(TuitionNotFoundException::new);
		List<UUID> classIds = command.schoolClassIds().stream().distinct().toList();
		if (!classIds.isEmpty() && command.studentId() != null) {
			throw new TuitionValidationException("A fee cannot target both classes and a student");
		}
		BigDecimal amount = normalizeAmount(command.amount());
		String currency = normalizeCurrency(command.currency());
		boolean typeChanged = !java.util.Objects.equals(command.feeTypeId(), fee.feeTypeId());
		boolean dueDateChanged = !fee.dueDate().equals(command.dueDate());
		boolean scopeChanged = classIds.isEmpty() != fee.schoolClassIds().isEmpty()
			|| !java.util.Objects.equals(command.studentId(), fee.studentId());
		boolean termsChanged = typeChanged || dueDateChanged || amount.compareTo(fee.amount()) != 0
			|| command.paymentTerms() != null || command.removePaymentTerms();
		if ((termsChanged || scopeChanged || !currency.equals(fee.currency()) || !classIds.containsAll(fee.schoolClassIds()))
			&& !tuitionRepository.findChargedStudentIds(feeId).isEmpty()) {
			throw new FeeAlreadyBilledException();
		}
		String typeCode = fee.feeTypeCode();
		String typeName = fee.feeTypeName();
		if (typeChanged) {
			var type = tuitionRepository.findFeeTypeForUpdate(command.feeTypeId(), establishmentId)
				.filter(TuitionFeeType::enabled).orElseThrow(TuitionNotFoundException::new);
			typeCode = type.code();
			typeName = type.name();
		}
		String name = required(command.name(), "name", 120);
		String description = command.description() == null || command.description().isBlank() ? null
			: required(command.description(), "description", 500);
		if (DefaultTuitionFeeType.OTHER.code().equals(typeCode) && description == null) {
			throw new FeeDescriptionRequiredException();
		}
		if (dueDateChanged && (command.dueDate() == null || command.dueDate().isBefore(year.startsOn())
			|| command.dueDate().isAfter(year.endsOn()))) {
			throw new TuitionValidationException("Due date must be within the academic year");
		}
		List<UUID> added = classIds.stream().filter(id -> !fee.schoolClassIds().contains(id)).toList();
		if (!activeClassIds.containsAll(added)) {
			throw new TuitionNotFoundException();
		}
		if (command.studentId() != null && scopeChanged) {
			try {
				studentApplicationService.findById(establishmentId, command.studentId(), actor);
			} catch (StudentNotFoundException exception) {
				throw new TuitionNotFoundException();
			} catch (StudentAccessDeniedException exception) {
				throw new TuitionAccessDeniedException();
			}
		}
		TuitionFee updated;
		try {
			updated = tuitionRepository.updateFee(new TuitionFee(fee.id(), establishmentId, academicYearId, command.feeTypeId(),
				typeCode, typeName, name, amount, currency, command.dueDate(), classIds, command.studentId(), fee.enabled(),
				fee.createdAt(), description));
		} catch (DataIntegrityViolationException exception) {
			throw new TuitionConflictException();
		}
		if (termsChanged) {
			paymentSchedules.updateFeePlans(updated, command.paymentTerms(), command.removePaymentTerms(), actor.username());
		}
		int createdCharges = scopeChanged || !added.isEmpty()
			? applyFeeToCurrentEnrollments(updated, command.deferralApprovalReason(), actor) : 0;
		if (command.studentId() != null && scopeChanged && createdCharges == 0) {
			throw new TuitionValidationException("The selected student must have an active enrollment in this academic year");
		}
		return new FeeCreationResult(updated, createdCharges);
	}

	/**
	 * Ajoute des classes à un frais qui en cible déjà ; montant, échéance et créances existantes ne changent pas.
	 * Aucune classe ne se retire : ses élèves sont peut-être déjà facturés.
	 */
	@Transactional
	public FeeCreationResult addFeeClasses(UUID establishmentId, UUID academicYearId, UUID feeId, List<UUID> schoolClassIds,
		String deferralApprovalReason, EmployeeActor actor) {
		validateYear(establishmentId, academicYearId, actor);
		try {
			// Même verrou que l'inscription : un élève inscrit au même moment ne peut pas échapper au frais.
			schoolCalendarApplicationService.lockYearForEnrollment(establishmentId, academicYearId, actor);
			if (!findClassIds(establishmentId, actor).containsAll(schoolClassIds)) { throw new TuitionNotFoundException(); }
		} catch (AcademicCalendarNotFoundException | SchoolCatalogNotFoundException exception) {
			throw new TuitionNotFoundException();
		} catch (AcademicCalendarAccessDeniedException | SchoolCatalogAccessDeniedException exception) {
			throw new TuitionAccessDeniedException();
		}
		TuitionFee fee = tuitionRepository.findFee(feeId, establishmentId, academicYearId)
			.filter(TuitionFee::enabled).orElseThrow(TuitionNotFoundException::new);
		if (fee.studentId() != null || fee.schoolClassIds().isEmpty()) {
			throw new TuitionValidationException("Classes can only be added to a fee that already targets classes");
		}
		List<UUID> added = schoolClassIds.stream().distinct().filter(id -> !fee.schoolClassIds().contains(id)).toList();
		TuitionFee extended = added.isEmpty() ? fee
			: tuitionRepository.extendFeeClasses(feeId, establishmentId, academicYearId, added);
		return new FeeCreationResult(extended, applyFeeToCurrentEnrollments(extended, deferralApprovalReason, actor));
	}

	@Transactional
	public int applyFee(UUID establishmentId, UUID academicYearId, UUID feeId, String deferralApprovalReason,
		EmployeeActor actor) {
		validateYear(establishmentId, academicYearId, actor);
		TuitionFee fee = tuitionRepository.findFee(feeId, establishmentId, academicYearId)
			.filter(TuitionFee::enabled).orElseThrow(TuitionNotFoundException::new);
		return applyFeeToCurrentEnrollments(fee, deferralApprovalReason, actor);
	}

	@Transactional(readOnly = true)
	public List<ChargeBalance> findStudentCharges(UUID establishmentId, UUID academicYearId, UUID studentId, EmployeeActor actor) {
		validateYear(establishmentId, academicYearId, actor);
		validateStudent(establishmentId, studentId, actor);
		return toBalances(paymentOrder.ordered(tuitionRepository.findChargesForStudentAndYear(establishmentId, studentId, academicYearId)));
	}

	@Transactional(readOnly = true)
	public List<ChargeBalance> findStudentChargesForGuardian(UUID establishmentId, UUID studentId,
		UUID academicYearId) {
		requireTuitionLicense(establishmentId);
		List<StudentFeeCharge> charges = tuitionRepository.findChargesForStudentAndYear(
			establishmentId, studentId, academicYearId);
		return toBalances(paymentOrder.ordered(charges));
	}

	@Transactional(readOnly = true)
	public List<PaymentEntry> findPaymentsForGuardian(UUID establishmentId, UUID studentId,
		UUID academicYearId, UUID chargeId, LocalDate from, LocalDate to) {
		requireGuardianPeriod(establishmentId, studentId, academicYearId, chargeId, from, to);
		return withReversals(establishmentId, chargeId, tuitionRepository.findPaymentsForChargeBetween(chargeId, establishmentId,
			studentId, startOf(from), endOf(to)));
	}

	@Transactional(readOnly = true)
	public ResultPage<PaymentEntry> searchPaymentsForGuardian(UUID establishmentId, UUID studentId,
		UUID academicYearId, UUID chargeId, LocalDate from, LocalDate to, int page, int size) {
		if (!ResultPage.accepts(page, size, null)) {
			throw new TuitionValidationException("Invalid page or size");
		}
		requireGuardianPeriod(establishmentId, studentId, academicYearId, chargeId, from, to);
		var result = tuitionRepository.findPaymentPageForChargeBetween(chargeId, establishmentId, studentId, startOf(from), endOf(to), page, size);
		return new ResultPage<>(withReversals(establishmentId, chargeId, result.content()), page, size, result.totalElements());
	}

	private void requireGuardianPeriod(UUID establishmentId, UUID studentId, UUID academicYearId, UUID chargeId, LocalDate from, LocalDate to) {
		requireTuitionLicense(establishmentId);
		if (from == null || to == null || to.isBefore(from)
			|| java.time.temporal.ChronoUnit.DAYS.between(from, to) >= 366) {
			throw new TuitionValidationException("Payment history range must be valid and not exceed 366 days");
		}
		tuitionRepository.findCharge(chargeId, establishmentId, studentId, academicYearId)
			.orElseThrow(TuitionNotFoundException::new);
	}

	private List<PaymentEntry> withReversals(UUID establishmentId, UUID chargeId, List<TuitionPayment> payments) {
		var reversed = scheduleRepository.reversedByPayment(establishmentId, List.of(chargeId));
		return payments.stream().map(payment -> new PaymentEntry(payment, reversed.getOrDefault(payment.id(), BigDecimal.ZERO))).toList();
	}

	private static java.time.Instant startOf(LocalDate day) { return day.atStartOfDay(ZoneOffset.UTC).toInstant(); }

	private static java.time.Instant endOf(LocalDate day) { return startOf(day.plusDays(1)).minusNanos(1); }


	/** Le nombre de requêtes est constant : seule la page affichée est détaillée, les totaux viennent de la base. */
	@Transactional(readOnly = true)
	public OutstandingCharges findOutstanding(UUID establishmentId, UUID academicYearId, OutstandingFilter filter,
		EmployeeActor actor) {
		validateYear(establishmentId, academicYearId, actor);
		String search = searchTerm(filter.search(), filter.page(), filter.size());
		var query = new OutstandingChargeRepository.Query(establishmentId, academicYearId, search, filter.schoolClassId(),
			filter.feeTypeId(), filter.dueStatus(), paymentOrder.configuration(establishmentId).enabled(),
			paymentSchedules.today(establishmentId), filter.page(), filter.size());
		var totals = outstandingCharges.totals(query);
		return new OutstandingCharges(toBalances(outstandingCharges.findPage(query)), filter.page(), filter.size(),
			totals.stream().mapToLong(OutstandingChargeRepository.CurrencyTotal::charges).sum(), totals);
	}

	/** Les dates sont celles du fuseau de l’établissement, bornes comprises. */
	@Transactional(readOnly = true)
	public PaymentHistory findPaymentHistory(UUID establishmentId, UUID academicYearId, PaymentHistoryFilter filter, EmployeeActor actor) {
		validateYear(establishmentId, academicYearId, actor);
		String search = searchTerm(filter.search(), filter.page(), filter.size());
		if (filter.from() != null && filter.to() != null && filter.to().isBefore(filter.from())) {
			throw new TuitionValidationException("to must not be before from");
		}
		var zone = java.time.ZoneId.of(scheduleRepository.reminderSettings(establishmentId).zoneId());
		var query = new PaymentHistoryRepository.Query(establishmentId, academicYearId, search,
			filter.schoolClassId(), filter.feeTypeId(), filter.from() == null ? null : filter.from().atStartOfDay(zone).toInstant(),
			filter.to() == null ? null : filter.to().plusDays(1).atStartOfDay(zone).toInstant(), filter.page(), filter.size());
		var totals = paymentHistory.totals(query);
		return new PaymentHistory(paymentHistory.findPage(query), filter.page(), filter.size(),
			totals.stream().mapToLong(PaymentHistoryRepository.CurrencyTotal::payments).sum(), totals);
	}

	private static String searchTerm(String value, int page, int size) {
		if (page < 0 || size < 1 || size > MAX_OUTSTANDING_PAGE_SIZE) {
			throw new TuitionValidationException("page must be non-negative and size between 1 and " + MAX_OUTSTANDING_PAGE_SIZE);
		}
		String search = value == null || value.isBlank() ? null : value.strip();
		if (search != null && search.length() > 100) {
			throw new TuitionValidationException("search must not exceed 100 characters");
		}
		return search;
	}

	@Transactional
	public PaymentResult recordPayment(UUID establishmentId, UUID academicYearId, UUID studentId, UUID chargeId,
		BigDecimal amount, String paymentMethodCode, String reference, EmployeeActor actor) {
        return recordPayment(establishmentId,academicYearId,studentId,chargeId,amount,paymentMethodCode,reference,null,actor);
    }
    @Transactional
    public PaymentResult recordPayment(UUID establishmentId,UUID academicYearId,UUID studentId,UUID chargeId,
        BigDecimal amount,String paymentMethodCode,String reference,String description,EmployeeActor actor) {
        return recordPayment(establishmentId,academicYearId,studentId,chargeId,amount,paymentMethodCode,reference,description,null,actor);
    }
    @Transactional
    public PaymentResult recordPayment(UUID establishmentId,UUID academicYearId,UUID studentId,UUID chargeId,
        BigDecimal amount,String paymentMethodCode,String reference,String description,String derogationReason,EmployeeActor actor) {
		validateYear(establishmentId, academicYearId, actor);
		validateStudent(establishmentId, studentId, actor);
		tuitionRepository.findCharge(chargeId, establishmentId, studentId, academicYearId).orElseThrow(TuitionNotFoundException::new);
		var result = paymentRecorder.record(establishmentId, studentId, chargeId, amount,
			paymentMethodCode, reference, actor.username(), List.of(), description, derogationReason);
		return new PaymentResult(result.payment(), result.charge(), result.totalPaid(), result.balance());
	}

	@Transactional(readOnly = true)
	public Receipt findReceipt(UUID establishmentId, UUID academicYearId, UUID paymentId, EmployeeActor actor) {
		validateYear(establishmentId, academicYearId, actor);
		return receipt(establishmentId, academicYearId, tuitionRepository.findPayment(paymentId, establishmentId, academicYearId)
			.orElseThrow(TuitionNotFoundException::new));
	}

	/** Reçu d'un paiement de l'enfant ; l'appelant a déjà vérifié le lien du tuteur avec l'élève. */
	@Transactional(readOnly = true)
	public Receipt findReceiptForGuardian(UUID establishmentId, UUID studentId, UUID academicYearId, UUID paymentId) {
		requireTuitionLicense(establishmentId);
		return receipt(establishmentId, academicYearId, tuitionRepository.findPayment(paymentId, establishmentId, academicYearId)
			.filter(payment -> payment.studentId().equals(studentId)).orElseThrow(TuitionNotFoundException::new));
	}

	private Receipt receipt(UUID establishmentId, UUID academicYearId, TuitionPayment payment) {
		StudentFeeCharge charge = tuitionRepository.findChargesForStudentAndYear(establishmentId, payment.studentId(), academicYearId).stream()
			.filter(item -> item.id().equals(payment.chargeId())).findFirst().orElseThrow(TuitionNotFoundException::new);
        return new Receipt(payment, charge, payment.balanceAfterPayment(),
			scheduleRepository.reversedByPayment(establishmentId, List.of(charge.id())).getOrDefault(payment.id(), BigDecimal.ZERO));
	}

	@Transactional(readOnly = true)
	public List<TuitionPaymentMethod> findPaymentMethods(UUID establishmentId, EmployeeActor actor) {
		requireEstablishment(establishmentId, actor);
		return tuitionRepository.findPaymentMethods(establishmentId);
	}

	@Transactional
	public TuitionPaymentMethod renamePaymentMethod(UUID establishmentId, String code, String name, EmployeeActor actor) {
		requireEstablishment(establishmentId, actor);
		String normalizedCode = required(code, "code", 40).toUpperCase(Locale.ROOT);
		String normalizedName = required(name, "name", 100);
		return tuitionRepository.updatePaymentMethodLabel(establishmentId, normalizedCode, normalizedName)
			.orElseThrow(TuitionNotFoundException::new);
	}

	@Transactional
	public void deletePaymentMethod(UUID establishmentId, String code, EmployeeActor actor) {
		requireEstablishment(establishmentId, actor);
		String normalizedCode = required(code, "code", 40).toUpperCase(Locale.ROOT);
		if (!tuitionRepository.disablePaymentMethod(establishmentId, normalizedCode)) {
			throw new TuitionNotFoundException();
		}
	}

	@Transactional(readOnly = true)
	public List<TuitionFeeType> findFeeTypes(UUID establishmentId, EmployeeActor actor) {
		requireEstablishment(establishmentId, actor);
		var types = tuitionRepository.findFeeTypes(establishmentId);
        return paymentOrder.configuration(establishmentId).enabled() ? types.stream().sorted(java.util.Comparator.comparingInt(TuitionFeeType::paymentPriority)).toList() : types;
	}

	@Transactional
	public TuitionFeeType createFeeType(UUID establishmentId, String code, String name, EmployeeActor actor) {
		requireEstablishment(establishmentId, actor);
        establishments.findByIdForUpdate(establishmentId).orElseThrow(TuitionNotFoundException::new);
		String normalizedCode = required(code, "code", 40).toUpperCase(Locale.ROOT);
		String normalizedName = required(name, "name", 100);
		if (!normalizedCode.matches("[A-Z][A-Z0-9_]*")) {
			throw new TuitionValidationException("Fee type code must use uppercase letters, numbers, and underscores");
		}
		if (DefaultTuitionFeeType.isReserved(normalizedCode, normalizedName)
			|| tuitionRepository.feeTypeCodeExists(establishmentId, normalizedCode)
			|| tuitionRepository.feeTypeNameExists(establishmentId, normalizedName)) {
			throw new TuitionConflictException();
		}
		try {
			return tuitionRepository.saveFeeType(new TuitionFeeTypeDraft(establishmentId, normalizedCode, normalizedName));
		} catch (DataIntegrityViolationException exception) {
			throw new TuitionConflictException();
		}
	}

	@Transactional
	public TuitionFeeType renameFeeType(UUID establishmentId, UUID feeTypeId, String name, EmployeeActor actor) {
		requireEstablishment(establishmentId, actor);
        establishments.findByIdForUpdate(establishmentId).orElseThrow(TuitionNotFoundException::new);
		TuitionFeeType current = tuitionRepository.findFeeTypeForUpdate(feeTypeId, establishmentId)
			.filter(TuitionFeeType::enabled).orElseThrow(TuitionNotFoundException::new);
		requireCustomFeeType(current);
		String normalizedName = required(name, "name", 100);
		if (DefaultTuitionFeeType.isReserved(null, normalizedName)
			|| tuitionRepository.feeTypeNameExistsExcept(establishmentId, normalizedName, feeTypeId)) {
			throw new TuitionConflictException();
		}
		try {
			return tuitionRepository.updateFeeTypeName(current.id(), establishmentId, normalizedName);
		} catch (DataIntegrityViolationException exception) {
			throw new TuitionConflictException();
		}
	}

	/** Réglage propre à l’école, permis aussi sur les types système. */
	@Transactional
	public TuitionFeeType requireFeeTypeForCertificate(UUID establishmentId, UUID feeTypeId, boolean required, EmployeeActor actor) {
		requireEstablishment(establishmentId, actor);
		TuitionFeeType current = tuitionRepository.findFeeTypeForUpdate(feeTypeId, establishmentId)
			.filter(TuitionFeeType::enabled).orElseThrow(TuitionNotFoundException::new);
		return tuitionRepository.updateFeeTypeCertificateRequired(current.id(), establishmentId, required);
	}

	@Transactional
	public void deleteFeeType(UUID establishmentId, UUID feeTypeId, EmployeeActor actor) {
		requireEstablishment(establishmentId, actor);
        establishments.findByIdForUpdate(establishmentId).orElseThrow(TuitionNotFoundException::new);
		TuitionFeeType current = tuitionRepository.findFeeTypeForUpdate(feeTypeId, establishmentId)
			.orElseThrow(TuitionNotFoundException::new);
		requireCustomFeeType(current);
		if (tuitionRepository.isFeeTypeUsed(feeTypeId, establishmentId)) {
			throw new TuitionFeeTypeConflictException("A fee type already used by a fee cannot be deleted");
		}
		if (!tuitionRepository.disableFeeType(feeTypeId, establishmentId)) {
			throw new TuitionNotFoundException();
		}
	}

	private void requireCustomFeeType(TuitionFeeType type) {
		if (type.system()) {
			throw new TuitionFeeTypeConflictException("System fee types cannot be modified or deleted");
		}
	}

	@Transactional
	public List<TuitionPaymentMethod> replacePaymentMethods(UUID establishmentId,
		List<PaymentMethodInput> inputs, EmployeeActor actor) {
		requireEstablishment(establishmentId, actor);
		if (inputs == null || inputs.isEmpty()) {
			throw new TuitionValidationException("At least one payment method is required");
		}
		List<TuitionPaymentMethod> methods = new ArrayList<>();
		for (PaymentMethodInput input : inputs) {
			String code = required(input.code(), "code", 40).toUpperCase(Locale.ROOT);
			if (!code.matches("[A-Z][A-Z0-9_]*")) {
				throw new TuitionValidationException("Payment method code must contain uppercase letters, numbers, or underscores");
			}
			String name = required(input.name(), "name", 100);
			if (methods.stream().anyMatch(method -> method.code().equals(code))) {
				throw new TuitionValidationException("Payment method codes must be unique");
			}
			methods.add(new TuitionPaymentMethod(UUID.randomUUID(), establishmentId, code, name, true));
		}
		tuitionRepository.replacePaymentMethods(establishmentId, methods);
		return methods;
	}

	/** Élèves, créances existantes et modèles sont lus en lot : le nombre de requêtes ne dépend pas du nombre d’élèves. */
	private int applyFeeToCurrentEnrollments(TuitionFee fee, String deferralApprovalReason, EmployeeActor actor) {
		List<Enrollment> targeted = findEnrollments(fee, actor).stream()
			.filter(enrollment -> enrollment.active() && fee.appliesTo(enrollment.studentId(), enrollment.schoolClassId())).toList();
		if (targeted.isEmpty()) {
			return 0;
		}
		try {
			var classIds = fee.schoolClassIds().isEmpty() ? null : findClassIds(fee.establishmentId(), actor);
			var charged = tuitionRepository.findChargedStudentIds(fee.id());
			List<Enrollment> missing = targeted.stream()
				.filter(enrollment -> (classIds == null || classIds.contains(enrollment.schoolClassId()))
					&& !charged.contains(enrollment.studentId())).toList();
			if (missing.isEmpty()) {
				return 0;
			}
			Map<UUID, Student> students = studentApplicationService.findActiveByIds(fee.establishmentId(),
				missing.stream().map(Enrollment::studentId).toList(), actor).stream()
				.collect(java.util.stream.Collectors.toMap(Student::id, java.util.function.Function.identity()));
			List<Enrollment> chargeable = missing.stream().filter(enrollment -> students.containsKey(enrollment.studentId())).toList();
			paymentSchedules.initializeAll(fee, chargeable, students, deferralApprovalReason, actor.username());
			return chargeable.size();
		} catch (SchoolCatalogNotFoundException | StudentNotFoundException exception) {
			return 0;
		} catch (SchoolCatalogAccessDeniedException | StudentAccessDeniedException exception) {
			throw new TuitionAccessDeniedException();
		}
	}

	private java.util.Set<UUID> findClassIds(UUID establishmentId, EmployeeActor actor) {
		return schoolCatalogApplicationService.findClasses(establishmentId, actor).stream().map(SchoolClass::id)
			.collect(java.util.stream.Collectors.toSet());
	}

	private List<Enrollment> findEnrollments(TuitionFee fee, EmployeeActor actor) {
		try {
			return enrollmentApplicationService.findAll(fee.establishmentId(), fee.academicYearId(), actor);
		} catch (EnrollmentNotFoundException | AcademicCalendarNotFoundException exception) {
			throw new TuitionNotFoundException();
		} catch (EnrollmentAccessDeniedException | AcademicCalendarAccessDeniedException exception) {
			throw new TuitionAccessDeniedException();
		}
	}

	/** Soldes d'une liste de créances d'un même établissement, calculés en lot. */
	private List<ChargeBalance> toBalances(List<StudentFeeCharge> charges) {
		if (charges.isEmpty()) {
			return List.of();
		}
		UUID school = charges.getFirst().establishmentId();
		List<UUID> ids = charges.stream().map(StudentFeeCharge::id).toList();
		var eligibility = paymentOrder.eligibilities(charges);
		var payments = tuitionRepository.findPaymentsForCharges(ids).stream()
			.collect(java.util.stream.Collectors.groupingBy(TuitionPayment::chargeId));
		var paidByCharge = scheduleRepository.paidByCharge(school, ids);
		var dueStates = scheduleRepository.dueStates(school, ids, paymentSchedules.today(school));
		var reversed = scheduleRepository.reversedByPayment(school, ids);
		// Une créance fermée est ramenée à ce qui a été payé : seules les créances sans solde sont à vérifier.
		var closed = scheduleRepository.closedByEnrollmentCancellation(school, charges.stream()
			.filter(charge -> charge.amount().compareTo(paidByCharge.getOrDefault(charge.id(), BigDecimal.ZERO)) == 0)
			.map(StudentFeeCharge::id).toList());
		return charges.stream().map(charge -> {
			BigDecimal paid = paidByCharge.getOrDefault(charge.id(), BigDecimal.ZERO);
			var due = dueStates.get(charge.id());
			var chargePayments = payments.getOrDefault(charge.id(), List.of());
			Map<UUID, BigDecimal> chargeReversals = new HashMap<>();
			for (var payment : chargePayments) {
				if (reversed.containsKey(payment.id())) { chargeReversals.put(payment.id(), reversed.get(payment.id())); }
			}
			return new ChargeBalance(charge, paid, charge.amount().subtract(paid), due == null ? BigDecimal.ZERO : due.overdueBalance(),
				due == null || due.nextDueDate() == null ? charge.dueDate() : due.nextDueDate(), closed.contains(charge.id()),
				chargePayments, chargeReversals, eligibility.get(charge.id()));
		}).toList();
	}

	private void validateStudent(UUID establishmentId, UUID studentId, EmployeeActor actor) {
		requireEstablishment(establishmentId, actor);
		try {
			studentApplicationService.findById(establishmentId, studentId, actor);
		} catch (StudentNotFoundException exception) {
			throw new TuitionNotFoundException();
		} catch (StudentAccessDeniedException exception) {
			throw new TuitionAccessDeniedException();
		}
	}

	private AcademicYear validateYear(UUID establishmentId, UUID academicYearId, EmployeeActor actor) {
		requireEstablishment(establishmentId, actor);
		try {
			return schoolCalendarApplicationService.findYear(establishmentId, academicYearId, actor);
		} catch (AcademicCalendarNotFoundException exception) {
			throw new TuitionNotFoundException();
		} catch (AcademicCalendarAccessDeniedException exception) {
			throw new TuitionAccessDeniedException();
		}
	}

	private void requireEstablishment(UUID establishmentId, EmployeeActor actor) {
		requireTuitionLicense(establishmentId);
		try {
			boolean accessible = employeeApplicationService.findEstablishments(actor).stream()
				.anyMatch(establishment -> establishment.enabled() && establishment.id().equals(establishmentId));
			if (!accessible) {
				throw new TuitionNotFoundException();
			}
		} catch (EmployeeAccessDeniedException exception) {
			throw new TuitionAccessDeniedException();
		}
	}

	private void requireTuitionLicense(UUID establishmentId) {
		if (!licenseApplicationService.canAccessFeature(establishmentId, LicenseFeature.TUITION,
			java.time.Instant.now())) {
			throw new TuitionAccessDeniedException();
		}
	}

	private List<UUID> resolveSchoolClassIds(CreateTuitionFeeCommand command) {
		if (command.schoolClassIds() == null) {
			return command.schoolClassId() == null ? List.of() : List.of(command.schoolClassId());
		}
		List<UUID> ids = command.schoolClassIds();
		if (command.schoolClassId() != null || ids.isEmpty() || ids.stream().anyMatch(java.util.Objects::isNull)
			|| new java.util.HashSet<>(ids).size() != ids.size()) {
			throw new TuitionValidationException("Provide either schoolClassId or a non-empty schoolClassIds list with unique non-null IDs");
		}
		return List.copyOf(ids);
	}

	private BigDecimal normalizeAmount(BigDecimal amount) {
		if (amount == null || amount.signum() <= 0 || amount.scale() > 2) {
			throw new TuitionValidationException("Amount must be positive and have at most two decimal places");
		}
		try {
			return amount.setScale(2, RoundingMode.UNNECESSARY);
		} catch (ArithmeticException exception) {
			throw new TuitionValidationException("Amount must have at most two decimal places");
		}
	}

	private String normalizeCurrency(String currency) {
		String normalized = required(currency, "currency", 3).toUpperCase(Locale.ROOT);
		if (!normalized.matches("[A-Z]{3}")) {
			throw new TuitionValidationException("Currency must be a three-letter code");
		}
		return normalized;
	}

	private String required(String value, String field, int maxLength) {
		if (value == null || value.isBlank() || value.strip().length() > maxLength) {
			throw new TuitionValidationException(field + " is required and must not exceed " + maxLength + " characters");
		}
		return value.strip();
	}

	public record FeeCreationResult(TuitionFee fee, int chargesCreated) { }
	public record PaymentMethodInput(String code, String name) { }
	/**
	 * @param overdueBalance part des échéances dont le délai de grâce est dépassé
	 * @param nextDueDate plus proche échéance non soldée, à défaut la date du frais
	 * @param closedByCancellation créance fermée par l’annulation de l’inscription, recalculée à la réinscription
	 * @param reversedByPayment montant annulé ou remboursé, pour les seuls versements concernés
	 */
	public record ChargeBalance(StudentFeeCharge charge, BigDecimal paid, BigDecimal balance,
		BigDecimal overdueBalance, LocalDate nextDueDate, boolean closedByCancellation, List<TuitionPayment> payments,
		Map<UUID, BigDecimal> reversedByPayment, com.galactique.gestionecole.tuition.domain.PaymentOrder.Eligibility paymentEligibility) {
		public boolean overdue() { return overdueBalance.signum() > 0; }
	}
	public record PaymentEntry(TuitionPayment payment, BigDecimal reversedAmount) { }
	public record OutstandingFilter(String search, UUID schoolClassId, UUID feeTypeId,
		OutstandingChargeRepository.DueStatus dueStatus, int page, int size) { }
	public record OutstandingCharges(List<ChargeBalance> content, int page, int size, long totalElements,
		List<OutstandingChargeRepository.CurrencyTotal> totals) { }
	public record PaymentHistoryFilter(String search, UUID schoolClassId, UUID feeTypeId, LocalDate from, LocalDate to, int page, int size) { }
	public record PaymentHistory(List<PaymentHistoryRepository.Entry> content, int page, int size,
		long totalElements, List<PaymentHistoryRepository.CurrencyTotal> totals) { }
	public record PaymentResult(TuitionPayment payment, StudentFeeCharge charge,
		BigDecimal totalPaid, BigDecimal balance) { }
	/** Les montants du reçu restent ceux du versement ; {@code reversedAmount} indique ce qui a été annulé ou remboursé depuis. */
	public record Receipt(TuitionPayment payment, StudentFeeCharge charge, BigDecimal balanceAfterPayment, BigDecimal reversedAmount) { }
}
