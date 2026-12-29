package com.galactique.gestionecole.tuition.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import com.galactique.gestionecole.enrollments.application.EnrollmentApplicationService;
import com.galactique.gestionecole.enrollments.application.EnrollmentFeeChargeGateway;
import com.galactique.gestionecole.enrollments.domain.EnrollmentRepository;
import com.galactique.gestionecole.modules.domain.SchoolModule;
import com.galactique.gestionecole.modules.domain.SchoolModuleRepository;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYearRepository;
import com.galactique.gestionecole.students.domain.Student;
import com.galactique.gestionecole.students.domain.StudentRepository;
import com.galactique.gestionecole.support.SchoolWorld;
import com.galactique.gestionecole.support.SchoolWorld.Person;
import com.galactique.gestionecole.support.SchoolWorld.School;
import com.galactique.gestionecole.support.SqlStatementCounter;
import com.galactique.gestionecole.tuition.application.CreateTuitionFeeCommand;
import com.galactique.gestionecole.tuition.application.PaymentScheduleApplicationService;
import com.galactique.gestionecole.tuition.application.PaymentScheduleCommands;
import com.galactique.gestionecole.tuition.application.TuitionApplicationService;
import com.galactique.gestionecole.tuition.application.TuitionApplicationService.PaymentMethodInput;
import com.galactique.gestionecole.tuition.application.TuitionValidationException;
import com.galactique.gestionecole.tuition.domain.PaymentPlanTerms;
import com.galactique.gestionecole.tuition.domain.PaymentScheduleRepository;
import com.galactique.gestionecole.tuition.domain.PaymentScheduleRepository.Installment;
import com.galactique.gestionecole.tuition.domain.TuitionRepository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Lectures bornées et écritures en lot des frais, vérifiées sur plusieurs écoles. */
@SpringBootTest(properties = {"management.health.mail.enabled=false",
	"spring.datasource.url=jdbc:h2:mem:tuition_batch_tests;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
@ActiveProfiles("local")
class TuitionBatchTests {
	private static final LocalDate DUE = LocalDate.of(2027, 1, 15);

	@TestConfiguration
	static class Instrumentation {
		@Bean
		static SqlStatementCounter sqlStatementCounter() {
			return new SqlStatementCounter();
		}
	}

	@Autowired ApplicationContext context;
	@Autowired JdbcTemplate jdbc;
	@Autowired ObjectMapper json;
	@Autowired SqlStatementCounter sql;
	@Autowired TuitionApplicationService tuition;
	@Autowired TuitionRepository fees;
	@Autowired PaymentScheduleRepository schedules;
	@Autowired PaymentScheduleApplicationService payments;
	@Autowired EnrollmentRepository enrollments;
	@Autowired StudentRepository students;
	@Autowired EnrollmentApplicationService roster;
	@Autowired EnrollmentFeeChargeGateway enrollmentFees;
	SchoolWorld world;

	@BeforeEach
	void setUpWorld() {
		world = new SchoolWorld(context);
	}

	@Test
	void creatingAndApplyingAFeeUsesTheSameNumberOfStatementsWhateverTheNumberOfStudents() throws Exception {
		School small = world.school();
		School large = world.school();
		students(small, 2);
		students(large, 40);
		UUID smallType = feeType(small);
		UUID largeType = feeType(large);

		int few = sql.count(() -> assertEquals(2, create(small, smallType, "Cantine", List.of(small.classId()), depositTerms())));
		int many = sql.count(() -> assertEquals(40, create(large, largeType, "Cantine", List.of(large.classId()), depositTerms())));
		assertEquals(few, many);

		assertEquals(40, count("student_fee_charges", large));
		assertEquals(40, count("student_payment_schedules", large));
		assertEquals(80, count("student_payment_installments", large));
		assertEquals(40, count("tuition_financial_events", large));
		assertEquals(0, new BigDecimal("4000").compareTo(jdbc.queryForObject(
			"SELECT SUM(amount) FROM student_payment_installments WHERE establishment_id = ?", BigDecimal.class, large.id())));

		// Une nouvelle application ne crée rien ; seuls les nouveaux inscrits sont complétés.
		UUID smallFee = fees.findFees(small.id(), small.yearId()).getFirst().id();
		UUID largeFee = fees.findFees(large.id(), large.yearId()).getFirst().id();
		assertEquals(0, tuition.applyFee(large.id(), large.yearId(), largeFee, null, SchoolWorld.PLATFORM));
		students(small, 1);
		students(large, 30);
		few = sql.count(() -> assertEquals(1, tuition.applyFee(small.id(), small.yearId(), smallFee, null, SchoolWorld.PLATFORM)));
		many = sql.count(() -> assertEquals(30, tuition.applyFee(large.id(), large.yearId(), largeFee, null, SchoolWorld.PLATFORM)));
		assertEquals(few, many);
		assertEquals(70, count("student_fee_charges", large));
	}

	@Test
	void aFeeCreatedForAClassKeepsTheSameScheduleAndHistoryAsAnEnrollment() throws Exception {
		School school = world.school();
		UUID grouped = world.student(school);
		UUID type = feeType(school);
		create(school, type, "Scolarité", List.of(), depositTerms());
		UUID enrolledLater = world.student(school);
		var enrollment = enrollments.findByEstablishmentIdAndAcademicYearIdAndStudentId(school.id(), school.yearId(), enrolledLater).orElseThrow();
		enrollmentFees.applyFees(enrollment, List.of(), null, SchoolWorld.PLATFORM);

		assertEquals(row(enrolledLater, "legacy, gross_amount, discount_amount, minimum_at_enrollment, terms_snapshot, lifecycle, plan_id, created_by", "student_payment_schedules"),
			row(grouped, "legacy, gross_amount, discount_amount, minimum_at_enrollment, terms_snapshot, lifecycle, plan_id, created_by", "student_payment_schedules"));
		assertEquals(row(enrolledLater, "name, amount, currency, due_date, fee_id", "student_fee_charges"),
			row(grouped, "name, amount, currency, due_date, fee_id", "student_fee_charges"));
		assertEquals(row(enrolledLater, "kind, reason, created_by", "tuition_financial_events"), row(grouped, "kind, reason, created_by", "tuition_financial_events"));
		JsonNode single = history(enrolledLater);
		JsonNode batch = history(grouped);
		assertEquals(single.at("/installments").size(), batch.at("/installments").size());
		for (int index = 0; index < 2; index++) {
			for (String field : List.of("order", "label", "originalAmount", "amount", "paid", "dueOn", "graceEndsOn", "requiredAtEnrollment",
				"deposit", "dateRule", "lifecycle", "deferred", "settledAt", "currency", "feeName")) {
				assertEquals(single.at("/installments").get(index).get(field), batch.at("/installments").get(index).get(field), field);
			}
		}
		assertEquals(single.at("/schedule/terms"), batch.at("/schedule/terms"));
		assertEquals(enrollments.findByEstablishmentIdAndAcademicYearIdAndStudentId(school.id(), school.yearId(), grouped).orElseThrow().id().toString(),
			batch.at("/schedule/enrollmentId").asString());
	}

	@Test
	void plansFollowTheEnrollmentTypeAndArchivedOrCancelledStudentsAreNotCharged() throws Exception {
		School school = world.school();
		UUID fresh = world.student(school);
		UUID former = world.student(school);
		UUID previousYear = context.getBean(AcademicYearRepository.class).save(school.id(), "Avant", LocalDate.of(2019, 9, 1), LocalDate.of(2020, 6, 30)).id();
		enrollments.save(school.id(), former, previousYear, school.classId(), null, false, "admin-tech");
		UUID archived = world.student(school);
		students.archive(archived, school.id());
		UUID cancelled = world.student(school);
		cancel(school, cancelled);
		UUID type = feeType(school);
		for (String enrollmentType : List.of("NEW", "RENEWAL")) {
			payments.createPlan(school.id(), new PaymentScheduleCommands.Plan(type, null, null, List.of(), List.of(), enrollmentType, enrollmentType, true, null,
				enrollmentType.equals("NEW") ? depositTerms() : fullTerms()), SchoolWorld.PLATFORM);
		}
		assertEquals(2, create(school, type, "Scolarité", List.of(), null));
		assertEquals(2, installments(school, fresh).size());
		assertEquals(1, installments(school, former).size());
	}

	@Test
	void aRefusedDeferralLeavesNoFeeAndNoCharge() throws Exception {
		School school = world.school();
		students(school, 3);
		UUID type = feeType(school);
		assertThrows(TuitionValidationException.class, () -> create(school, type, "Report", List.of(), deferredTerms()));
		assertEquals(0, count("tuition_fee_definitions", school));
		assertEquals(0, count("student_fee_charges", school));
		assertEquals(0, count("student_payment_schedules", school));
	}

	@Test
	void boundedBalancesMatchTheReferenceViewsAcrossSchoolsPartialPaymentsAndReversals() throws Exception {
		List<School> schools = List.of(world.school(), world.school());
		for (School school : schools) {
			List<UUID> children = students(school, 3);
			UUID type = feeType(school);
			tuition.replacePaymentMethods(school.id(), List.of(new PaymentMethodInput("CASH", "Espèces")), SchoolWorld.PLATFORM);
			create(school, type, "Scolarité", List.of(), depositTerms());
			UUID paid = pay(school, children.get(0), "45.50");
			pay(school, children.get(0), "20");
			pay(school, children.get(1), "100");
			for (String amount : List.of("10.25", "5")) {
				payments.reverse(school.id(), school.yearId(), paid, UUID.randomUUID().toString(), new PaymentScheduleCommands.Reverse(new BigDecimal(amount),
					PaymentScheduleCommands.ReversalKind.REFUND, "Remboursement"), SchoolWorld.PLATFORM);
			}
		}
		LocalDate today = DUE.plusYears(1);
		for (School school : schools) {
			List<UUID> charges = jdbc.queryForList("SELECT id FROM student_fee_charges WHERE establishment_id = ?", UUID.class, school.id());
			Map<UUID, BigDecimal> expected = new HashMap<>();
			jdbc.query("SELECT id, paid FROM tuition_installment_balances WHERE establishment_id = ?",
				rs -> { expected.put(rs.getObject("id", UUID.class), rs.getBigDecimal("paid")); }, school.id());
			assertFalse(expected.values().stream().allMatch(value -> value.signum() == 0));

			var byCharge = schedules.installmentsByCharge(school.id(), charges).values().stream().flatMap(List::stream).toList();
			assertEquals(expected, paid(byCharge));
			List<Installment> one = new ArrayList<>();
			for (UUID charge : charges) {
				UUID student = jdbc.queryForObject("SELECT student_id FROM student_fee_charges WHERE id = ?", UUID.class, charge);
				one.addAll(schedules.installments(school.id(), student, charge));
				assertEquals(jdbc.queryForObject("SELECT COALESCE(SUM(net_amount), 0) FROM tuition_net_payments WHERE charge_id = ?", BigDecimal.class, charge),
					fees.sumPayments(charge));
				assertEquals(paidIn(school, student), schedules.installments(school.id(), school.yearId(), filter(student, null)).stream()
					.map(Installment::paid).reduce(BigDecimal.ZERO, BigDecimal::add));
			}
			assertEquals(expected, paid(one));
			assertEquals(expected, paid(schedules.installments(school.id(), school.yearId(), filter(null, null))));
			assertEquals(2, schedules.installments(school.id(), school.yearId(), filter(null, "PAID")).stream().filter(item -> item.paid().signum() > 0).count());

			Map<UUID, BigDecimal> net = new HashMap<>();
			jdbc.query("SELECT charge_id, SUM(net_amount) AS paid FROM tuition_net_payments WHERE establishment_id = ? GROUP BY charge_id",
				rs -> { net.put(rs.getObject("charge_id", UUID.class), rs.getBigDecimal("paid")); }, school.id());
			assertEquals(net, schedules.paidByCharge(school.id(), charges));
			Map<UUID, BigDecimal> overdue = new HashMap<>();
			jdbc.query("SELECT charge_id, SUM(remaining) AS overdue FROM tuition_installment_balances WHERE establishment_id = ? AND lifecycle = 'ACTIVE' AND remaining > 0 GROUP BY charge_id",
				rs -> { overdue.put(rs.getObject("charge_id", UUID.class), rs.getBigDecimal("overdue")); }, school.id());
			Map<UUID, BigDecimal> actual = new HashMap<>();
			schedules.dueStates(school.id(), charges, today).forEach((charge, state) -> actual.put(charge, state.overdueBalance()));
			assertEquals(overdue, actual);
			for (UUID payment : jdbc.queryForList("SELECT id FROM tuition_payments WHERE establishment_id = ?", UUID.class, school.id())) {
				for (var allocation : schedules.allocations(school.id(), payment)) {
					assertEquals(0, jdbc.queryForObject("SELECT net_amount FROM tuition_net_allocations WHERE id = ?", BigDecimal.class, allocation.id())
						.compareTo(allocation.amount().subtract(allocation.reversed())));
				}
			}
		}
		UUID foreign = jdbc.queryForList("SELECT id FROM student_fee_charges WHERE establishment_id = ?", UUID.class, schools.get(1).id()).getFirst();
		assertEquals(Map.of(), schedules.installmentsByCharge(schools.get(0).id(), List.of(foreign)));
	}

	@Test
	void aClassRosterIsReadInBulkInEnrollmentOrderAndOnlyForTheRequestedClassAndRoom() throws Exception {
		School school = world.school();
		UUID room = jdbc.queryForObject("SELECT id FROM classrooms WHERE school_class_id = ?", UUID.class, school.classId());
		List<UUID> children = students(school, 12);
		Instant start = Instant.now().truncatedTo(ChronoUnit.SECONDS);
		for (int index = 0; index < children.size(); index++) {
			// Ordre d'inscription inverse de l'ordre de création des fiches.
			jdbc.update("UPDATE enrollments SET created_at = ? WHERE student_id = ?", java.sql.Timestamp.from(start.minusSeconds(index)), children.get(index));
		}
		jdbc.update("UPDATE enrollments SET classroom_id = ? WHERE student_id IN (?, ?)", room, children.get(3), children.get(7));
		students.archive(children.get(0), school.id());
		cancel(school, children.get(1));
		UUID other = students.save(school.id(), "Autre", "Classe").id();
		UUID otherClass = world.schoolClass(school, "5");
		world.enroll(school, other, otherClass);

		List<UUID> expected = IntStream.rangeClosed(2, 11).map(index -> 13 - index).mapToObj(children::get).toList();
		assertEquals(expected, ids(roster.findStudentsByClass(school.id(), school.yearId(), school.classId(), SchoolWorld.PLATFORM)));
		assertEquals(List.of(children.get(7), children.get(3)),
			ids(roster.findStudentsByClass(school.id(), school.yearId(), school.classId(), room, SchoolWorld.PLATFORM)));
		int many = sql.count(() -> roster.findStudentsByClass(school.id(), school.yearId(), school.classId(), SchoolWorld.PLATFORM));
		int one = sql.count(() -> assertEquals(List.of(other), ids(roster.findStudentsByClass(school.id(), school.yearId(), otherClass, SchoolWorld.PLATFORM))));
		assertEquals(one, many);
	}

	@Test
	void guardianRemindersSkipSchoolsWithoutPortalOrTuitionBeforePaging() throws Exception {
		School open = world.school();
		School closed = world.school();
		UUID first = world.student(open);
		UUID second = world.student(closed);
		Person parent = world.guardian(first, second);
		for (School school : List.of(open, closed)) {
			create(school, feeType(school), "Scolarité", List.of(), depositTerms());
		}
		Instant at = Instant.parse("2027-01-10T08:00:00Z");
		List<String> openIds = new ArrayList<>(List.of(remind(open, first, 0, at), remind(open, first, 1, at)));
		openIds.sort(null);
		String recent = remind(closed, second, 0, at.plusSeconds(60));
		remind(closed, second, 1, at.plusSeconds(60));

		reminders(parent, 0, 1).andExpect(jsonPath("$.notifications[0].studentId").value(second.toString()));
		reminders(parent, 0, 50).andExpect(jsonPath("$.notifications", hasSize(4)));
		for (var expected : java.util.Map.of(first, 2, second, 2, world.student(open), 0).entrySet()) {
			world.send(get("/api/v1/guardian/payment-notifications").param("studentId", expected.getKey().toString()), parent.email(), null,
				"can_guardian_read_children").andExpect(status().isOk()).andExpect(jsonPath("$.notifications", hasSize(expected.getValue())))
				.andExpect(jsonPath("$.notifications[?(@.studentId != '" + expected.getKey() + "')]", hasSize(0)));
		}
		var modules = context.getBean(SchoolModuleRepository.class);
		for (SchoolModule module : List.of(SchoolModule.PARENT_PORTAL, SchoolModule.TUITION)) {
			modules.save(closed.id(), module, false, "admin-tech", at);
			reminders(parent, 0, 1).andExpect(jsonPath("$.notifications[*].id", contains(openIds.get(0))));
			reminders(parent, 1, 1).andExpect(jsonPath("$.notifications[*].id", contains(openIds.get(1))));
			reminders(parent, 2, 1).andExpect(jsonPath("$.notifications", hasSize(0)));
			modules.save(closed.id(), module, true, "admin-tech", at);
		}
		reminders(parent, 0, 50).andExpect(jsonPath("$.notifications", hasSize(4)));
		assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM tuition_payment_notifications WHERE id = ?", Integer.class, UUID.fromString(recent)));
		modules.save(closed.id(), SchoolModule.PARENT_PORTAL, false, "admin-tech", at);
		modules.save(open.id(), SchoolModule.PARENT_PORTAL, false, "admin-tech", at);
		reminders(parent, 0, 50).andExpect(jsonPath("$.notifications", hasSize(0)));
	}

	private org.springframework.test.web.servlet.ResultActions reminders(Person parent, int page, int size) throws Exception {
		return world.send(get("/api/v1/guardian/payment-notifications").param("page", "" + page).param("size", "" + size), parent.email(), null,
			"can_guardian_read_children").andExpect(status().isOk());
	}

	private String remind(School school, UUID student, int installment, Instant at) {
		UUID id = UUID.randomUUID();
		schedules.notification(new PaymentScheduleRepository.Notification(id, installments(school, student).get(installment).id(), school.id(), student,
			"Élève Test", "DUE_SOON", LocalDate.of(2027, 1, 10), "Rappel", at));
		return id.toString();
	}

	private List<Installment> installments(School school, UUID student) {
		return schedules.installments(school.id(), school.yearId(), filter(student, null));
	}

	private static PaymentScheduleRepository.Filter filter(UUID student, String status) {
		return new PaymentScheduleRepository.Filter(student, null, null, null, null, status, false, DUE, 0, 100);
	}

	private BigDecimal paidIn(School school, UUID student) {
		return jdbc.queryForObject("SELECT SUM(paid) FROM tuition_installment_balances WHERE establishment_id = ? AND student_id = ?", BigDecimal.class,
			school.id(), student);
	}

	private static Map<UUID, BigDecimal> paid(List<Installment> items) {
		Map<UUID, BigDecimal> result = new HashMap<>();
		items.forEach(item -> result.put(item.id(), item.paid()));
		return result;
	}

	private static List<UUID> ids(List<Student> students) {
		return students.stream().map(Student::id).toList();
	}

	private List<UUID> students(School school, int count) {
		return IntStream.range(0, count).mapToObj(index -> world.student(school)).toList();
	}

	private void cancel(School school, UUID student) {
		enrollments.cancel(enrollments.findByEstablishmentIdAndAcademicYearIdAndStudentId(school.id(), school.yearId(), student).orElseThrow(),
			Instant.now(), "admin-tech", "Départ");
	}

	private UUID feeType(School school) {
		return tuition.createFeeType(school.id(), "TYPE_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(), "Type " + UUID.randomUUID(), SchoolWorld.PLATFORM).id();
	}

	private int create(School school, UUID type, String name, List<UUID> classes, PaymentPlanTerms terms) {
		return tuition.createFee(school.id(), school.yearId(), new CreateTuitionFeeCommand(name, new BigDecimal("100.00"), "XAF", DUE, type, null, null,
			classes.isEmpty() ? null : classes, terms, null, null), SchoolWorld.PLATFORM).chargesCreated();
	}

	private UUID pay(School school, UUID student, String amount) {
		UUID charge = jdbc.queryForObject("SELECT id FROM student_fee_charges WHERE student_id = ?", UUID.class, student);
		return tuition.recordPayment(school.id(), school.yearId(), student, charge, new BigDecimal(amount), "CASH", null, SchoolWorld.PLATFORM).payment().id();
	}

	private int count(String table, School school) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE establishment_id = ?", Integer.class, school.id());
	}

	private Map<String, Object> row(UUID student, String columns, String table) {
		return new HashMap<>(jdbc.queryForMap("SELECT " + columns + " FROM " + table + " WHERE student_id = ?", student));
	}

	private JsonNode history(UUID student) {
		return json.readTree(jdbc.queryForObject("SELECT after_json FROM tuition_financial_events WHERE student_id = ?", String.class, student));
	}

	private static PaymentPlanTerms.Value cash(String value) {
		return new PaymentPlanTerms.Value(new BigDecimal(value), null, null);
	}

	private static PaymentPlanTerms.Item item(String label, String amount) {
		return new PaymentPlanTerms.Item(label, amount == null ? null : cash(amount), new PaymentPlanTerms.DateRule(PaymentPlanTerms.Anchor.FIXED, DUE, null), false, 5);
	}

	private static PaymentPlanTerms depositTerms() {
		return new PaymentPlanTerms(PaymentPlanTerms.Mode.INSTALLMENTS, PaymentPlanTerms.ChargeMode.ANNUAL, cash("40"), null, false, null, null, false, false,
			List.of(item("Solde", "60")), null, null, null, null, null, 5);
	}

	private static PaymentPlanTerms deferredTerms() {
		return new PaymentPlanTerms(PaymentPlanTerms.Mode.DEFERRED, PaymentPlanTerms.ChargeMode.ANNUAL, null, null, false, null, null, true, false,
			List.of(item("Solde", null)), null, null, null, null, null, 5);
	}

	private static PaymentPlanTerms fullTerms() {
		return new PaymentPlanTerms(PaymentPlanTerms.Mode.FULL, PaymentPlanTerms.ChargeMode.ANNUAL, null, null, false, null, null, false, true,
			List.of(), null, null, null, null, null, 0);
	}
}
