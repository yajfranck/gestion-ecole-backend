package com.galactique.gestionecole.tuition.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.enrollments.application.EnrollmentApplicationService;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.schoolclasses.application.CreateSchoolClassCommand;
import com.galactique.gestionecole.schoolclasses.application.SchoolCatalogApplicationService;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYearRepository;
import com.galactique.gestionecole.students.domain.StudentRepository;
import com.galactique.gestionecole.support.LicensedEstablishmentFixture;
import com.galactique.gestionecole.tuition.application.CreateTuitionFeeCommand;
import com.galactique.gestionecole.tuition.application.PaymentOrderBlockedException;
import com.galactique.gestionecole.tuition.application.PaymentOrderConfigurationService;
import com.galactique.gestionecole.tuition.application.TuitionApplicationService;
import com.galactique.gestionecole.tuition.application.TuitionFeeTypeProvisioningService;
import com.galactique.gestionecole.tuition.domain.PaymentOrder;

/** Élève importé dont l'inscription est réglée avant la configuration de l'ordre de paiement. */
@SpringBootTest
@ActiveProfiles("local")
class ImportedStudentPaymentOrderTests {
	private static final EmployeeActor ACTOR = new EmployeeActor("admin-tech");
	private static final List<String> ORDER = List.of("PREINSCRIPTION", "INSCRIPTION", "SCOLARITE", "EXAMEN", "DOSSIER", "AUTRES");

	@Autowired EstablishmentRepository schools;
	@Autowired LicenseApplicationService licenses;
	@Autowired AcademicYearRepository years;
	@Autowired StudentRepository students;
	@Autowired SchoolCatalogApplicationService catalog;
	@Autowired EnrollmentApplicationService enrollments;
	@Autowired TuitionApplicationService tuition;
	@Autowired TuitionFeeTypeProvisioningService feeTypes;
	@Autowired PaymentOrderConfigurationService orders;

	private UUID school;
	private UUID year;
	private UUID student;

	@Test
	void stillOwesPreRegistrationAndTuitionWhenTheseFeesExistedBeforeTheImport() {
		setUp();
		createFee("PREINSCRIPTION");
		createFee("INSCRIPTION");
		createFee("SCOLARITE");
		importStudent();
		pay("INSCRIPTION");
		configureOrder();
		assertPreRegistrationIsDueFirst();
	}

	@Test
	void stillOwesPreRegistrationAndTuitionWhenTheseFeesAreDefinedAfterThePayment() {
		setUp();
		createFee("INSCRIPTION");
		importStudent();
		pay("INSCRIPTION");
		configureOrder();
		// Un type ordonné sans frais défini n'a pas de montant : rien n'est encore dû.
		assertEquals(List.of("INSCRIPTION"), charges().stream().map(item -> item.charge().name()).toList());
		createFee("PREINSCRIPTION");
		createFee("SCOLARITE");
		assertPreRegistrationIsDueFirst();
	}

	private void assertPreRegistrationIsDueFirst() {
		assertEquals(List.of("PREINSCRIPTION", "INSCRIPTION", "SCOLARITE"), charges().stream().map(item -> item.charge().name()).toList());
		assertEquals(List.of(100, 0, 100), charges().stream().map(item -> item.balance().intValue()).toList());
		assertTrue(charges().get(2).paymentEligibility().blocked());
		assertThrows(PaymentOrderBlockedException.class, () -> pay("SCOLARITE"));
		pay("PREINSCRIPTION");
		pay("SCOLARITE");
	}

	private void setUp() {
		school = LicensedEstablishmentFixture.create(schools, licenses, "IMP-" + UUID.randomUUID().toString().substring(0, 8), "Import School").id();
		year = years.save(school, "2026-27", LocalDate.of(2026, 1, 1), LocalDate.of(2027, 12, 31)).id();
		feeTypes.provisionDefaults(school);
		tuition.replacePaymentMethods(school, List.of(new TuitionApplicationService.PaymentMethodInput("CASH", "Espèces")), ACTOR);
	}

	private void importStudent() {
		UUID schoolClass = catalog.createClass(school, new CreateSchoolClassCommand("6", "Sixième", null), ACTOR).id();
		student = students.save(school, "Ada", "Import").id();
		enrollments.createImported(school, year, student, schoolClass, null, null, ACTOR);
	}

	private void createFee(String code) {
		tuition.createFee(school, year, new CreateTuitionFeeCommand(code, new BigDecimal("100"), "XAF", LocalDate.of(2026, 10, 1),
			feeType(code), null, null, null), ACTOR);
	}

	private void configureOrder() {
		orders.save(school, true, PaymentOrder.Mode.FULL_PAYMENT, orders.get(school, ACTOR).version(),
			ORDER.stream().map(code -> new PaymentOrderConfigurationService.Entry(feeType(code), true)).toList(), ACTOR);
	}

	private void pay(String fee) {
		UUID charge = charges().stream().filter(item -> item.charge().name().equals(fee)).findFirst().orElseThrow().charge().id();
		tuition.recordPayment(school, year, student, charge, new BigDecimal("100"), "CASH", null, ACTOR);
	}

	private List<TuitionApplicationService.ChargeBalance> charges() {
		return tuition.findStudentCharges(school, year, student, ACTOR);
	}

	private UUID feeType(String code) {
		return tuition.findFeeTypes(school, ACTOR).stream().filter(type -> type.code().equals(code)).findFirst().orElseThrow().id();
	}
}
