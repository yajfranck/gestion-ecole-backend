package com.galactique.gestionecole.tuition.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import tools.jackson.databind.ObjectMapper;

import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.schoolclasses.application.CreateSchoolClassCommand;
import com.galactique.gestionecole.schoolclasses.application.SchoolCatalogApplicationService;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYearRepository;
import com.galactique.gestionecole.students.domain.StudentRepository;
import com.galactique.gestionecole.support.LicensedEstablishmentFixture;
import com.galactique.gestionecole.tuition.application.CreateTuitionFeeCommand;
import com.galactique.gestionecole.tuition.application.PaymentOrderService;
import com.galactique.gestionecole.tuition.application.PaymentScheduleManager;
import com.galactique.gestionecole.tuition.application.TuitionApplicationService;
import com.galactique.gestionecole.tuition.application.TuitionApplicationService.ChargeBalance;
import com.galactique.gestionecole.tuition.application.TuitionApplicationService.OutstandingFilter;
import com.galactique.gestionecole.tuition.domain.OutstandingChargeRepository.DueStatus;
import com.galactique.gestionecole.tuition.domain.PaymentOrder;
import com.galactique.gestionecole.tuition.domain.PaymentScheduleRepository;
import com.galactique.gestionecole.tuition.domain.StudentFeeCharge;
import com.galactique.gestionecole.tuition.domain.TuitionRepository;
import com.jayway.jsonpath.JsonPath;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:outstanding_tests;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("local")
class OutstandingChargesTests {
	private static final EmployeeActor ACTOR = new EmployeeActor("admin-tech");
	private static final LocalDate TODAY = LocalDate.of(2026, 12, 3);
	/** Par thread : les invitations envoyées en arrière-plan après un versement ne faussent pas la mesure. */
	private static final ThreadLocal<AtomicInteger> STATEMENTS = ThreadLocal.withInitial(AtomicInteger::new);

	@TestConfiguration
	static class Configuration {
		@Bean @Primary Clock testFinancialClock() { return Clock.fixed(Instant.parse("2026-12-03T12:00:00Z"), ZoneOffset.UTC); }

		/** Compte les requêtes au niveau JDBC : Hibernate et JdbcTemplate passent par la même source. */
		@Bean static BeanPostProcessor countingDataSource() {
			return new BeanPostProcessor() {
				@Override public Object postProcessAfterInitialization(Object bean, String name) {
					return bean instanceof DataSource source ? new CountingDataSource(source) : bean;
				}
			};
		}
	}

	private static final class CountingDataSource extends DelegatingDataSource {
		CountingDataSource(DataSource target) { super(target); }
		@Override public Connection getConnection() throws SQLException {
			Connection connection = super.getConnection();
			return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {Connection.class}, (proxy, method, args) -> {
				if (method.getName().startsWith("prepare") || method.getName().equals("createStatement")) { STATEMENTS.get().incrementAndGet(); }
				try { return method.invoke(connection, args); }
				catch (InvocationTargetException exception) { throw exception.getCause(); }
			});
		}
	}

	@Autowired MockMvc mvc;
	@Autowired ObjectMapper json;
	@Autowired JdbcTemplate jdbc;
	@Autowired EstablishmentRepository schools;
	@Autowired LicenseApplicationService licenses;
	@Autowired AcademicYearRepository years;
	@Autowired StudentRepository students;
	@Autowired SchoolCatalogApplicationService catalog;
	@Autowired TuitionApplicationService tuition;
	@Autowired TuitionRepository fees;
	@Autowired PaymentScheduleManager manager;
	@Autowired PaymentScheduleRepository schedules;
	@Autowired PaymentOrderService order;

	private record Fixture(UUID school, UUID year, List<UUID> types, List<UUID> fees) {
		String year(String path) { return "/api/v1/establishments/" + school + "/school-years/" + year + path; }
	}

	private Fixture fixture() {
		var school = LicensedEstablishmentFixture.create(schools, licenses, "OUT-" + UUID.randomUUID().toString().substring(0, 8), "Outstanding School").id();
		jdbc.update("UPDATE platform_licenses SET valid_from=? WHERE establishment_id=?", java.sql.Timestamp.from(Instant.parse("2026-01-01T00:00:00Z")), school);
		var year = years.save(school, "2026-2027", LocalDate.of(2026, 9, 1), LocalDate.of(2027, 6, 30)).id();
		tuition.replacePaymentMethods(school, List.of(new TuitionApplicationService.PaymentMethodInput("CASH", "Espèces")), ACTOR);
		List<UUID> types = new ArrayList<>(), feeIds = new ArrayList<>();
		// L'échéance va à rebours de la priorité : le tri doit suivre la priorité seulement lorsqu'elle est activée.
		var dueDates = List.of("2027-03-01", "2026-11-01", "2026-10-01");
		for (int index = 0; index < 3; index++) {
			var type = tuition.createFeeType(school, "TYPE" + index, "Type " + index, ACTOR);
			types.add(type.id());
			feeIds.add(tuition.createFee(school, year, new CreateTuitionFeeCommand("Frais " + index, new BigDecimal("100"),
				"XAF", LocalDate.parse(dueDates.get(index)), type.id(), null, null, null), ACTOR).fee().id());
		}
		return new Fixture(school, year, types, feeIds);
	}

	private List<StudentFeeCharge> student(Fixture f, String firstName, String lastName, boolean scheduled) {
		var student = students.save(f.school(), firstName, lastName);
		return f.fees().stream().map(fee -> {
			var charge = fees.saveCharge(fees.findFee(fee, f.school(), f.year()).orElseThrow(), student);
			if (scheduled) { manager.ensureLegacy(charge, ACTOR.username()); }
			return charge;
		}).toList();
	}

	/** Un élève par situation : intact, versements, remboursement, ajustements, solde, exonération, sans échéancier. */
	private void situations(Fixture f) throws Exception {
		student(f, "Ada", "Intacte", true);
		var partial = student(f, "Bob", "Partiel", true);
		pay(f, partial.get(0), "40");
		pay(f, partial.get(1), "100");
		var refunded = student(f, "Cléo", "Remboursée", true);
		String payment = pay(f, refunded.get(1), "100");
		send(post(f.year("/payments/" + payment + "/reversals")).header("Idempotency-Key", UUID.randomUUID()),
			Map.of("amount", 25, "kind", "REFUND", "reason", "Remboursement"), "can_payment_refund").andExpect(status().isCreated());
		var adjusted = student(f, "Dan", "Ajusté", true);
		adjust(f, adjusted.get(0), Map.of("kind", "DISCOUNT", "discountAmount", 20, "reason", "Réduction"));
		adjust(f, adjusted.get(1), Map.of("kind", "RESCHEDULE", "reason", "Tranches", "installments", List.of(
			Map.of("label", "Dépassée", "amount", 30, "dueOn", "2026-11-01", "graceDays", 0),
			Map.of("label", "En grâce", "amount", 30, "dueOn", "2026-12-01", "graceDays", 10),
			Map.of("label", "Future", "amount", 40, "dueOn", "2027-05-01", "graceDays", 0))));
		pay(f, adjusted.get(1), "10");
		var closed = student(f, "Eva", "Close", true);
		adjust(f, closed.get(0), Map.of("kind", "WAIVE", "reason", "Exonération"));
		adjust(f, closed.get(1), Map.of("kind", "CANCEL", "reason", "Non applicable"));
		student(f, "Fay", "Historique", false);
	}

	@Test
	void pagedResultsMatchTheFormerPerChargeCalculation() throws Exception {
		var f = fixture();
		situations(f);
		for (String mode : Arrays.asList(null, "FULL_PAYMENT", "DUE_INSTALLMENTS")) {
			configure(f, mode);
			var charges = fees.findChargesForYear(f.school(), f.year());
			var expected = charges.stream().map(this::formerBalance).filter(item -> item.balance().signum() > 0).toList();
			List<ChargeBalance> actual = new ArrayList<>();
			for (int page = 0; page * 4 < expected.size(); page++) { actual.addAll(outstanding(f, null, null, page, 4).content()); }

			assertThat(actual).usingRecursiveFieldByFieldElementComparator().usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
				.containsExactlyInAnyOrderElementsOf(expected);
			assertThat(actual).extracting(ChargeBalance::overdue).contains(true, false);
			if (mode != null) { assertThat(actual).anyMatch(item -> item.paymentEligibility().blocked()); }
			for (int index = 1; index < actual.size(); index++) {
				var previous = actual.get(index - 1);
				var current = actual.get(index);
				int priorities = mode == null ? 0 : Integer.compare(previous.paymentEligibility().priority(), current.paymentEligibility().priority());
				assertThat(priorities < 0 || priorities == 0 && !previous.nextDueDate().isAfter(current.nextDueDate())).isTrue();
			}
			var total = outstanding(f, null, null, 0, 1);
			assertThat(total.totalElements()).isEqualTo(expected.size());
			assertThat(total.totals()).singleElement().satisfies(sum -> {
				assertThat(sum.balance()).isEqualByComparingTo(sum(expected.stream().map(ChargeBalance::balance).toList()));
				assertThat(sum.overdueBalance()).isEqualByComparingTo(sum(expected.stream().flatMap(item -> installments(item.charge()).stream())
					.filter(item -> item.overdue(TODAY)).map(PaymentScheduleRepository.Installment::balance).toList()));
			});
			for (var due : Arrays.asList(null, DueStatus.OVERDUE, DueStatus.NOT_OVERDUE)) {
				for (UUID type : Arrays.asList(null, f.types().get(0), f.types().get(1))) { expectFiltered(f, expected, type, due); }
			}

			// Les soldes d'un élève suivent le même calcul en lot.
			var student = charges.getFirst().studentId();
			assertThat(tuition.findStudentCharges(f.school(), f.year(), student, ACTOR)).usingRecursiveFieldByFieldElementComparator()
				.usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
				.containsExactlyInAnyOrderElementsOf(charges.stream().filter(item -> item.studentId().equals(student)).map(this::formerBalance).toList());
		}
	}

	@Test
	void aPageUsesAConstantNumberOfStatements() throws Exception {
		var f = fixture();
		situations(f);
		for (String mode : Arrays.asList(null, "FULL_PAYMENT", "DUE_INSTALLMENTS")) {
			configure(f, mode);
			int few = statements(f, 100);
			for (int index = 0; index < 12; index++) { pay(f, student(f, "Elève" + index, "Nombreux", true).getFirst(), "10"); }
			int many = statements(f, 100);
			assertThat(few).isPositive();
			assertThat(many).as("requêtes en mode %s", mode).isEqualTo(few).isLessThanOrEqualTo(35);
			STATEMENTS.get().set(0);
			var ids = fees.findChargesForYear(f.school(), f.year()).stream().map(StudentFeeCharge::studentId).distinct().toList();
			order.classroomAssignmentEligibilities(f.school(), f.year(), ids);
			assertThat(STATEMENTS.get().get()).isLessThanOrEqualTo(8);
		}
	}

	@Test
	void searchClassAndRequestLimitsAreApplied() throws Exception {
		var f = fixture();
		var schoolClass = catalog.createClass(f.school(), new CreateSchoolClassCommand("6", "Sixième", null), ACTOR).id();
		var otherClass = catalog.createClass(f.school(), new CreateSchoolClassCommand("5", "Cinquième", null), ACTOR).id();
		var ada = student(f, "Ada", "Love_lace", true).getFirst();
		student(f, "Bob", "Autre", true);
		jdbc.update("INSERT INTO enrollments(id,establishment_id,student_id,academic_year_id,school_class_id,created_at,status) VALUES(?,?,?,?,?,CURRENT_TIMESTAMP,'ACTIVE')",
			UUID.randomUUID(), f.school(), ada.studentId(), f.year(), schoolClass);

		for (String search : List.of("ADA", "love_lace ada", "ada love", ada.studentNumber().toLowerCase())) { expectTotal(f, "search=" + search, 3); }
		expectTotal(f, "search=e_l", 3);
		expectTotal(f, "search=a_a", 0);
		expectTotal(f, "search=%25", 0);
		expectTotal(f, "schoolClassId=" + schoolClass, 3);
		expectTotal(f, "schoolClassId=" + otherClass, 0);
		list(f, "schoolClassId=" + otherClass).andExpect(jsonPath("$.totals.length()").value(0)).andExpect(jsonPath("$.last").value(true));
		list(f, "size=4&page=1").andExpect(status().isOk()).andExpect(jsonPath("$.content.length()").value(2)).andExpect(jsonPath("$.first").value(false))
			.andExpect(jsonPath("$.last").value(true)).andExpect(jsonPath("$.totalPages").value(2))
			.andExpect(jsonPath("$.totals[0].currency").value("XAF")).andExpect(jsonPath("$.totals[0].balance").value(600));
		expectTotal(f, "feeTypeId=" + f.types().getFirst(), 2);
		expectTotal(f, "feeTypeId=" + f.types().getFirst() + "&dueStatus=OVERDUE", 0);
		expectTotal(f, "dueStatus=OVERDUE", 4);
		expectTotal(f, "dueStatus=NOT_OVERDUE&search=ada", 1);
		expectTotal(f, "feeTypeId=" + fixture().types().getFirst(), 0);
		for (String invalid : List.of("dueStatus=LATE", "feeTypeId=x", "size=0", "size=101", "page=-1", "schoolClassId=x", "search=" + "a".repeat(101))) {
			list(f, invalid).andExpect(status().isBadRequest());
		}
		send(get(f.year("/tuition-fees/outstanding")), null, "can_tuition_read").andExpect(status().isForbidden());
		var other = fixture();
		send(get("/api/v1/establishments/" + other.school() + "/school-years/" + f.year() + "/tuition-fees/outstanding"), null,
			"can_tuition_outstanding_read").andExpect(status().isNotFound());
	}

	/** Le contenu et les totaux doivent suivre les mêmes filtres. */
	private void expectFiltered(Fixture f, List<ChargeBalance> all, UUID type, DueStatus due) {
		var expected = all.stream().filter(item -> due == null || item.overdue() == (due == DueStatus.OVERDUE))
			.filter(item -> type == null || f.fees().get(f.types().indexOf(type)).equals(item.charge().feeId())).toList();
		var actual = outstanding(f, type, due, 0, 100);
		assertThat(actual.content()).extracting(item -> item.charge().id())
			.containsExactlyInAnyOrderElementsOf(expected.stream().map(item -> item.charge().id()).toList());
		assertThat(actual.totalElements()).isEqualTo(expected.size());
		assertThat(sum(actual.totals().stream().map(total -> total.balance()).toList()))
			.isEqualByComparingTo(sum(expected.stream().map(ChargeBalance::balance).toList()));
		if (due == DueStatus.NOT_OVERDUE) { assertThat(actual.totals()).allSatisfy(total -> assertThat(total.overdueBalance()).isZero()); }
	}

	/** Calcul historique, créance par créance, conservé ici comme référence. */
	private ChargeBalance formerBalance(StudentFeeCharge charge) {
		var config = order.configuration(charge.establishmentId());
		BigDecimal paid = fees.sumPayments(charge.id());
		List<PaymentOrder.Debt> debts = new ArrayList<>();
		for (var item : fees.findChargesForStudentAndYear(charge.establishmentId(), charge.studentId(), charge.academicYearId())) {
			var feeType = fees.findFee(item.feeId(), item.establishmentId(), item.academicYearId()).orElseThrow().feeTypeId();
			var type = config.feeTypes().stream().filter(candidate -> candidate.feeTypeId().equals(feeType)).findFirst().orElse(null);
			var schedule = schedules.schedule(item.establishmentId(), item.studentId(), item.id());
			var itemPaid = fees.sumPayments(item.id());
			var remaining = item.amount().subtract(itemPaid);
			if (type == null || schedule.isPresent() && !schedule.get().lifecycle().equals("ACTIVE") || remaining.signum() <= 0) { continue; }
			var installments = schedule.isPresent() ? installments(item) : List.of(new PaymentScheduleRepository.Installment(item.id(), item.id(),
				item.establishmentId(), item.studentId(), 0, item.name(), item.amount(), item.amount(), itemPaid, item.dueDate(), item.dueDate(),
				false, false, null, "ACTIVE", false, null, item.createdAt()));
			debts.add(new PaymentOrder.Debt(item, type, true, remaining, installments));
		}
		return new ChargeBalance(charge, paid, charge.amount().subtract(paid), sum(installments(charge).stream()
				.filter(item -> item.overdue(TODAY)).map(PaymentScheduleRepository.Installment::balance).toList()), nextDueDate(charge), false,
			fees.findPayments(charge.id()), schedules.reversals(charge.establishmentId(), charge.studentId()).stream()
				.filter(item -> item.chargeId().equals(charge.id())).collect(java.util.stream.Collectors.toMap(PaymentScheduleRepository.Reversal::paymentId,
					PaymentScheduleRepository.Reversal::amount, BigDecimal::add)), PaymentOrder.evaluate(config, order.chargePriority(config, charge), debts, TODAY));
	}

	private List<PaymentScheduleRepository.Installment> installments(StudentFeeCharge charge) {
		return schedules.installments(charge.establishmentId(), charge.studentId(), charge.id());
	}

	private LocalDate nextDueDate(StudentFeeCharge charge) {
		return installments(charge).stream().filter(item -> item.lifecycle().equals("ACTIVE") && item.balance().signum() > 0 && item.dueOn() != null)
			.map(PaymentScheduleRepository.Installment::dueOn).min(java.util.Comparator.naturalOrder()).orElse(charge.dueDate());
	}

	private static BigDecimal sum(List<BigDecimal> values) { return values.stream().reduce(BigDecimal.ZERO, BigDecimal::add); }

	private int statements(Fixture f, int size) {
		STATEMENTS.get().set(0);
		assertThat(outstanding(f, null, null, 0, size).content()).hasSizeGreaterThan(2);
		return STATEMENTS.get().get();
	}

	private TuitionApplicationService.OutstandingCharges outstanding(Fixture f, UUID feeType, DueStatus due, int page, int size) {
		return tuition.findOutstanding(f.school(), f.year(), new OutstandingFilter(null, null, feeType, due, page, size), ACTOR);
	}

	private ResultActions list(Fixture f, String query) throws Exception {
		return send(get(java.net.URI.create(f.year("/tuition-fees/outstanding?") + query.replace(" ", "%20"))), null, "can_tuition_outstanding_read");
	}

	private void expectTotal(Fixture f, String query, int expected) throws Exception {
		list(f, query).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(expected));
	}

	private void configure(Fixture f, String mode) throws Exception {
		var body = Map.of("enabled", mode != null, "mode", mode == null ? "FULL_PAYMENT" : mode, "version", order.configuration(f.school()).version(),
			"feeTypes", f.types().stream().map(type -> Map.of("feeTypeId", type, "blocking", true)).toList());
		send(put("/api/v1/establishments/" + f.school() + "/tuition-fee-types/payment-order"), body, "can_tuition_fee_type_update").andExpect(status().isOk());
	}

	private String pay(Fixture f, StudentFeeCharge charge, String amount) throws Exception {
		boolean blocked = order.eligibility(charge).blocked();
		assertThat(blocked).isFalse();
		return JsonPath.read(send(post(f.year("/students/" + charge.studentId() + "/tuition-fees/" + charge.id() + "/payments")),
			Map.of("amount", new BigDecimal(amount), "paymentMethodCode", "CASH"), "can_payment_record").andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString(), "$.id");
	}

	private void adjust(Fixture f, StudentFeeCharge charge, Map<String, Object> body) throws Exception {
		send(post(f.year("/students/" + charge.studentId() + "/payment-schedules/" + charge.id() + "/adjustments"))
			.header("Idempotency-Key", UUID.randomUUID()), body, "can_payment_schedule_update", "can_payment_schedule_override").andExpect(status().isOk());
	}

	private ResultActions send(MockHttpServletRequestBuilder request, Object body, String... permissions) throws Exception {
		request.with(user("admin-tech").authorities(Arrays.stream(permissions).map(SimpleGrantedAuthority::new).toList()));
		return mvc.perform(body == null ? request : request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
	}
}
