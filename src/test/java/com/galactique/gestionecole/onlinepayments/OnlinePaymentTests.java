package com.galactique.gestionecole.onlinepayments;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.galactique.gestionecole.onlinepayments.application.KeyCipher;
import com.galactique.gestionecole.onlinepayments.application.OnlinePaymentGateway;
import com.galactique.gestionecole.onlinepayments.application.OnlinePaymentService;
import com.galactique.gestionecole.support.SchoolWorld;
import com.galactique.gestionecole.tuition.application.TuitionApplicationService;
import com.galactique.gestionecole.tuition.application.TuitionFeeTypeProvisioningService;
import com.galactique.gestionecole.tuition.application.TuitionPaymentRecorder;
import com.jayway.jsonpath.JsonPath;

@SpringBootTest(properties = {"app.online-payments.interval=PT10H", "app.online-payments.encryption-key=MDEyMzQ1Njc4OTAxMjM0NTY3ODkwMTIzNDU2Nzg5MDE="})
@AutoConfigureMockMvc
@ActiveProfiles("local")
class OnlinePaymentTests {
	private static final String KEY = "pk.live-school-key-1234";

	static class FakeGateway implements OnlinePaymentGateway {
		final Map<String, Transaction> transactions = new ConcurrentHashMap<>();
		final List<Order> orders = new ArrayList<>();
		final List<String> keys = new ArrayList<>();
		volatile boolean down;

		@Override public boolean accepts(String key) { return !key.contains("bad"); }

		@Override public synchronized Checkout open(String key, Order order) {
			if (down) { throw new IllegalStateException("down"); }
			keys.add(key);
			orders.add(order);
			transactions.put("trx." + order.id(), new Transaction(State.PENDING, order.id(), order.amount(), order.currency()));
			return new Checkout("trx." + order.id(), "https://pay.example.org/" + order.id());
		}

		@Override public Transaction find(String key, String reference) {
			if (down) { throw new IllegalStateException("down"); }
			return transactions.get(reference);
		}

		@Override public void cancel(String key, String reference) {
			if (transactions.get(reference).state() != State.PENDING) { throw new IllegalStateException("not pending"); }
			settle(reference.substring(4), State.CANCELED);
		}

		void settle(String id, State state) { transactions.computeIfPresent("trx." + id, (key, old) -> new Transaction(state, id, old.amount(), old.currency())); }
	}

	@TestConfiguration
	static class Config {
		@Bean @Primary FakeGateway fakeGateway() { return new FakeGateway(); }
	}

	@Autowired private ApplicationContext context;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private FakeGateway gateway;
	@Autowired private OnlinePaymentService service;
	@Autowired private KeyCipher cipher;

	private SchoolWorld world;
	private SchoolWorld.School school;
	private SchoolWorld.Person parent;
	private UUID child;
	private UUID charge;
	private String base;

	@BeforeEach
	void setUp() throws Exception {
		world = new SchoolWorld(context);
		school = world.school();
		child = world.student(school);
		parent = world.guardian(child);
		charge = charge(school, child, 5000);
		base = base(school, child);
		gateway.down = false;
		context.getBean(TuitionApplicationService.class).replacePaymentMethods(school.id(), List.of(new TuitionApplicationService.PaymentMethodInput("CASH", "Espèces"),
			new TuitionApplicationService.PaymentMethodInput("ORANGE_MONEY", "Orange Money")), SchoolWorld.PLATFORM);
		saveKey(KEY).andExpect(status().isOk());
	}

	@Test
	void theSchoolKeyIsCheckedEncryptedAndNeverReturned() throws Exception {
		saveKey("pk_test.school-key").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("TEST_KEY_REFUSED"));
		saveKey("pk.bad-school-key").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_KEY"));
		String body = saveKey(KEY).andExpect(jsonPath("$.configured").value(true)).andExpect(jsonPath("$.keyHint").value("1234")).andReturn().getResponse().getContentAsString();
		assertFalse(body.contains(KEY));
		var row = jdbc.queryForMap("SELECT id, encrypted_key FROM online_payment_accounts WHERE establishment_id = ? AND active = TRUE", school.id());
		String encrypted = (String) row.get("encrypted_key");
		assertFalse(encrypted.contains("school-key"));
		assertEquals(KEY, cipher.decrypt(encrypted, (UUID) row.get("id")));
		assertThrows(IllegalStateException.class, () -> cipher.decrypt(encrypted, UUID.randomUUID()));
		assertNotEquals(encrypted, cipher.encrypt(KEY, (UUID) row.get("id")));
		world.send(put(school.url() + "/online-payment-settings"), world.employee(world.school()).email(), "{\"publicKey\":\"" + KEY + "\"}", "can_payment_method_update")
			.andExpect(status().isForbidden());

		world.send(delete(school.url() + "/online-payment-settings"), "admin-tech", null, "can_payment_method_update").andExpect(status().isNoContent());
		parent(get(options()), null).andExpect(status().isOk()).andExpect(jsonPath("$.available").value(false));
		start(1000, "ORANGE_MONEY").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ONLINE_PAYMENT_UNAVAILABLE"));
	}

	@Test
	void aConfirmedPaymentIsRecordedExactlyOnce() throws Exception {
		parent(get(options()), null).andExpect(jsonPath("$.available").value(true)).andExpect(jsonPath("$.methods", hasSize(1)))
			.andExpect(jsonPath("$.expectedAmount").value(5000.0)).andExpect(jsonPath("$.partialAllowed").value(true));
		String id = id(start(2000, "ORANGE_MONEY").andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING"))
			.andExpect(jsonPath("$.authorizationUrl").value(org.hamcrest.Matchers.startsWith("https://"))));
		var order = gateway.orders.getLast();
		assertEquals("cm.orange", order.channel());
		assertEquals("237699112233", order.phone());
		assertFalse(order.description().contains("Eleve"));
		start(1000, "ORANGE_MONEY").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_IN_PROGRESS"));
		assertEquals(0, recorded());

		gateway.settle(id, OnlinePaymentGateway.State.COMPLETE);
		due();
		try (var executor = Executors.newFixedThreadPool(4)) {
			for (int i = 0; i < 4; i++) {
				executor.submit(service::checkDue);
			}
		}
		parent(get(base + "/online-payments/" + id), null).andExpect(jsonPath("$.status").value("RECORDED")).andExpect(jsonPath("$.paymentId").isNotEmpty())
			.andExpect(jsonPath("$.authorizationUrl").value((Object) null));
		assertEquals(1, recorded());
		assertEquals("ORANGE_MONEY trx." + id, jdbc.queryForObject("SELECT CONCAT(payment_method_code, ' ', reference) FROM tuition_payments WHERE charge_id = ?", String.class, charge));
		parent(get(options()), null).andExpect(jsonPath("$.balance").value(3000.0)).andExpect(jsonPath("$.pending").value((Object) null));
	}

	@Test
	void refusesInvalidRequestsAndAFailedProviderNeverBlocksTheFee() throws Exception {
		start(5001, "ORANGE_MONEY").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_AMOUNT"));
		start("100.5", "ORANGE_MONEY", "699112233").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_AMOUNT"));
		start("1000", "ORANGE_MONEY", "222112233").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PHONE"));
		start(1000, "MTN_MOBILE_MONEY").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("METHOD_UNAVAILABLE"));
		start(1000, "CASH").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("METHOD_UNAVAILABLE"));
		gateway.down = true;
		start(1000, "ORANGE_MONEY").andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("PROVIDER_UNAVAILABLE"));
		gateway.down = false;
		String id = id(start(1000, "ORANGE_MONEY").andExpect(status().isCreated()));

		var stranger = world.guardian(world.student(school));
		world.send(get(base + "/online-payments/" + id), stranger.email(), null, "can_guardian_read_children").andExpect(status().isNotFound());
		world.send(post(base + "/tuition-fees/" + charge + "/online-payments"), stranger.email(), body("1000", "ORANGE_MONEY", "699112233"), "can_guardian_payment_write")
			.andExpect(status().isNotFound());
		world.send(post(base + "/tuition-fees/" + charge + "/online-payments"), parent.email(), body("1000", "ORANGE_MONEY", "699112233"), "can_guardian_read_children")
			.andExpect(status().isForbidden());

		parent(delete(base + "/online-payments/" + id), null).andExpect(jsonPath("$.status").value("CANCELED"));
		String second = id(start(1000, "ORANGE_MONEY").andExpect(status().isCreated()));
		gateway.settle(second, OnlinePaymentGateway.State.COMPLETE);
		parent(delete(base + "/online-payments/" + second), null).andExpect(jsonPath("$.status").value("RECORDED"));
		assertEquals(1, recorded());
	}

	@Test
	void moneyThatCannotBeRecordedWaitsForTheSchool() throws Exception {
		String id = id(start(5000, "ORANGE_MONEY"));
		context.getBean(TuitionPaymentRecorder.class).record(school.id(), child, charge, new BigDecimal("4000"), "CASH", null, "admin-tech");
		// La clé a changé entre-temps : le paiement ouvert avec l'ancienne reste vérifié.
		saveKey("pk.live-new-key-9999").andExpect(status().isOk());
		gateway.settle(id, OnlinePaymentGateway.State.COMPLETE);
		due();
		service.checkDue();
		staff(get(school.url() + "/online-payments").param("status", "TO_REVIEW"), null).andExpect(jsonPath("$", hasSize(1)))
			.andExpect(jsonPath("$[0].issue").value("BALANCE_EXCEEDED")).andExpect(jsonPath("$[0].studentName").isNotEmpty());
		world.send(get(school.url() + "/online-payment-settings"), "admin-tech", null, "can_payment_method_update").andExpect(jsonPath("$.toReview").value(1));
		assertEquals(1, recorded());
		String one = school.url() + "/online-payments/" + id;
		staff(post(one + "/retry"), null).andExpect(jsonPath("$.status").value("TO_REVIEW"));
		staff(post(one + "/resolution"), "{\"note\":\" \"}").andExpect(status().isBadRequest());
		staff(post(one + "/resolution"), "{\"note\":\"Remboursé au parent\"}").andExpect(jsonPath("$.status").value("RESOLVED"));
		staff(post(one + "/retry"), null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_REVIEWABLE"));

		String other = id(start(500, "ORANGE_MONEY"));
		gateway.transactions.put("trx." + other, new OnlinePaymentGateway.Transaction(OnlinePaymentGateway.State.COMPLETE, other, new BigDecimal("50"), "XAF"));
		due();
		service.checkDue();
		staff(get(school.url() + "/online-payments").param("status", "TO_REVIEW"), null).andExpect(jsonPath("$[0].issue").value("AMOUNT_MISMATCH"));
		staff(post(school.url() + "/online-payments/" + other + "/retry"), null).andExpect(status().isConflict());
		assertEquals(1, recorded());
	}

	private UUID charge(SchoolWorld.School school, UUID student, int amount) {
		context.getBean(TuitionFeeTypeProvisioningService.class).provisionDefaults(school.id());
		var now = java.sql.Timestamp.from(java.time.Instant.now());
		UUID fee = UUID.randomUUID();
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO tuition_fee_definitions (id, establishment_id, academic_year_id, name, amount, currency, due_date, created_at, fee_type_id) "
			+ "SELECT ?, ?, ?, 'Examen', ?, 'XAF', DATE '2030-01-01', ?, id FROM tuition_fee_types WHERE establishment_id = ? AND code = 'EXAMEN'",
			fee, school.id(), school.yearId(), amount, now, school.id());
		jdbc.update("INSERT INTO student_fee_charges (id, fee_id, establishment_id, academic_year_id, student_id, student_number, student_first_name, student_last_name, name, amount, currency, due_date, created_at) "
			+ "VALUES (?, ?, ?, ?, ?, 'x', 'x', 'x', 'Examen', ?, 'XAF', DATE '2030-01-01', ?)", id, fee, school.id(), school.yearId(), student, amount, now);
		return id;
	}

	private static String base(SchoolWorld.School school, UUID child) { return school.url() + "/guardians/me/children/" + child + "/school-years/" + school.yearId(); }

	private String options() { return base + "/tuition-fees/" + charge + "/online-payment-options"; }

	private void due() { jdbc.update("UPDATE online_payments SET next_check_at = created_at, checked_at = created_at WHERE status = 'PENDING' AND establishment_id = ?", school.id()); }

	private int recorded() { return jdbc.queryForObject("SELECT COUNT(*) FROM tuition_payments WHERE charge_id = ?", Integer.class, charge); }

	private ResultActions start(int amount, String method) throws Exception { return start(String.valueOf(amount), method, "699112233"); }

	private ResultActions start(String amount, String method, String phone) throws Exception {
		return parent(post(base + "/tuition-fees/" + charge + "/online-payments"), body(amount, method, phone));
	}

	private static String body(String amount, String method, String phone) {
		return "{\"amount\":" + amount + ",\"methodCode\":\"" + method + "\",\"phone\":\"" + phone + "\"}";
	}

	private static String id(ResultActions result) throws Exception { return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id"); }

	private ResultActions saveKey(String key) throws Exception {
		return world.send(put(school.url() + "/online-payment-settings"), "admin-tech", "{\"publicKey\":\"" + key + "\"}", "can_payment_method_update");
	}

	private ResultActions staff(MockHttpServletRequestBuilder request, String json) throws Exception {
		return world.send(request, "admin-tech", json, "can_tuition_read", "can_payment_record");
	}

	private ResultActions parent(MockHttpServletRequestBuilder request, String json) throws Exception {
		return world.send(request, parent.email(), json, "can_guardian_read_children", "can_guardian_payment_write");
	}
}
