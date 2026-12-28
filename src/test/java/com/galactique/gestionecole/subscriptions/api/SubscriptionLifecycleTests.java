package com.galactique.gestionecole.subscriptions.api;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.licenses.domain.LicenseFeature;
import com.galactique.gestionecole.support.SchoolWorld.Person;
import com.galactique.gestionecole.support.SchoolWorld.School;
import com.jayway.jsonpath.JsonPath;

class SubscriptionLifecycleTests extends SubscriptionTestSupport {
	@Test
	void theFullCycleGoesFromTrialToSuspensionAndBack() throws Exception {
		School school = world.school();
		LocalDate trialEnd = clock.today().plusDays(30);
		String id = subscribe(school, trialEnd, "");
		assertEquals("TRIAL", storedStatus(id));
		view(school).andExpect(jsonPath("$.subscription.balanceDue").value(100)).andExpect(jsonPath("$.readOnly").value(false))
			.andExpect(jsonPath("$.invoices[0].periodStart").value(trialEnd.toString())).andExpect(jsonPath("$.dueSoon").value(false))
			.andExpect(jsonPath("$.invoices[0].dueOn").value(trialEnd.plusDays(7).toString()));

		clock.moveTo(trialEnd);
		transition(id, "PENDING_PAYMENT");
		view(school).andExpect(jsonPath("$.dueSoon").value(true));
		write(school).andExpect(status().isCreated());
		clock.moveTo(trialEnd.plusDays(8));
		transition(id, "PAST_DUE");
		write(school).andExpect(status().isCreated());
		clock.moveTo(trialEnd.plusDays(13));
		// Avant même la tâche planifiée, l'écriture applique la transition.
		write(school).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SUBSCRIPTION_READ_ONLY"));
		assertEquals("SUSPENDED", storedStatus(id));
		transition(id, "SUSPENDED");
		view(school).andExpect(jsonPath("$.readOnly").value(true));
		world.send(get(school.url() + "/announcements"), ADMIN, null, "can_announcement_read").andExpect(status().isOk());

		admin("/subscriptions/" + id + "/reactivate", reason()).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("SUBSCRIPTION_PAYMENT_REQUIRED"));
		String invoice = lastInvoice(id);
		pay(invoice, "60").andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PARTIALLY_PAID"));
		write(school).andExpect(status().isForbidden());
		pay(invoice, "40").andExpect(jsonPath("$.status").value("PAID")).andExpect(jsonPath("$.balance").value(0));
		assertEquals("ACTIVE", storedStatus(id));
		write(school).andExpect(status().isCreated());

		clock.moveTo(trialEnd.plusMonths(1));
		transition(id, "EXPIRED");
		write(school).andExpect(status().isForbidden());
		admin("/subscriptions/" + id + "/invoices", null).andExpect(status().isCreated())
			.andExpect(jsonPath("$.periodStart").value(trialEnd.plusMonths(1).toString()));
		assertEquals("EXPIRED", storedStatus(id));
		pay(lastInvoice(id), "100").andExpect(status().isCreated());
		assertEquals("ACTIVE", storedStatus(id));
		write(school).andExpect(status().isCreated());
		world.send(get("/api/v1/admin/subscriptions/" + id + "/events"), ADMIN, null, PLATFORM).andExpect(status().isOk())
			.andExpect(jsonPath("$[*].toStatus", hasItems("PENDING_PAYMENT", "PAST_DUE", "SUSPENDED", "ACTIVE", "EXPIRED")))
			.andExpect(jsonPath("$[*].actor", hasItems("SYSTEM", ADMIN)));
	}

	@Test
	void reversingTheActivatingPaymentWithdrawsTheAccessAndKeepsTheHistory() throws Exception {
		School school = world.school();
		jdbc.update("DELETE FROM license_events WHERE license_id IN (SELECT id FROM platform_licenses WHERE establishment_id = ?)", school.id());
		jdbc.update("DELETE FROM platform_licenses WHERE establishment_id = ?", school.id());
		String id = subscribe(school, null, "");
		assertEquals("PENDING_PAYMENT", storedStatus(id));
		assertEquals(false, licensed(school));
		String invoice = lastInvoice(id);
		String paid = pay(invoice, "100").andReturn().getResponse().getContentAsString();
		assertEquals("ACTIVE", storedStatus(id));
		assertEquals(true, licensed(school));
		pay(invoice, "1").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SUBSCRIPTION_OVERPAYMENT"));
		admin("/invoices/" + invoice + "/cancel", reason()).andExpect(status().isConflict());

		String payment = JsonPath.read(paid, "$.payments[0].id");
		admin("/payments/" + payment + "/reversal", reason()).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(100))
			.andExpect(jsonPath("$.payments", hasSize(1))).andExpect(jsonPath("$.payments[0].reversalReason").value("Motif"));
		admin("/payments/" + payment + "/reversal", reason()).andExpect(status().isConflict());
		assertEquals("PENDING_PAYMENT", storedStatus(id));
		assertEquals(false, licensed(school));
		pay(invoice, "100").andExpect(status().isCreated()).andExpect(jsonPath("$.payments", hasSize(2)));
		assertEquals(true, licensed(school));
	}

	@Test
	void aManualDecisionIsReversibleExceptCancellation() throws Exception {
		School school = world.school();
		String id = subscribe(school, clock.today().plusDays(30), "");
		createSubscription(school, null, "").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SUBSCRIPTION_ALREADY_EXISTS"));
		admin("/subscriptions/" + id + "/suspend", "{\"reason\":\" \"}").andExpect(status().isBadRequest());
		admin("/subscriptions/" + id + "/suspend", reason()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUSPENDED"));
		admin("/subscriptions/" + id + "/suspend", reason()).andExpect(status().isConflict());
		pay(lastInvoice(id), "100").andExpect(status().isCreated());
		assertEquals("SUSPENDED", storedStatus(id));
		admin("/subscriptions/" + id + "/reactivate", reason()).andExpect(jsonPath("$.status").value("ACTIVE"));
		admin("/subscriptions/" + id + "/cancel", reason()).andExpect(jsonPath("$.status").value("CANCELLED"));
		admin("/subscriptions/" + id + "/reactivate", reason()).andExpect(status().isConflict());
		write(school).andExpect(status().isForbidden());

		String next = subscribe(school, null, "");
		write(school).andExpect(status().isForbidden());
		pay(lastInvoice(next), "100").andExpect(status().isCreated());
		write(school).andExpect(status().isCreated());
	}

	@Test
	void readOnlyCoversGuardianWritesButNotAdministration() throws Exception {
		School school = world.school();
		School free = world.school();
		UUID child = world.student(school);
		Person parent = world.guardian(child);
		Person employee = world.employee(school);
		String id = subscribe(school, clock.today().plusDays(30), "");
		String started = "{\"establishmentId\":\"" + school.id() + "\",\"studentId\":\"" + child + "\",\"subject\":\"a\",\"body\":\"x\"}";
		String conversation = JsonPath.read(world.send(post("/api/v1/guardians/me/conversations"), parent.email(), started, "can_guardian_read_children")
			.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
		String announcement = JsonPath.read(write(school).andReturn().getResponse().getContentAsString(), "$.id");
		world.send(post(school.url() + "/announcements/" + announcement + "/publish"), ADMIN, null, "can_announcement_publish").andExpect(status().isOk());
		admin("/subscriptions/" + id + "/suspend", reason()).andExpect(status().isOk());

		// Les accusés de lecture restent permis, avec les mêmes contrôles d'accès.
		String staffConversation = school.url() + "/conversations/" + conversation;
		world.send(post(staffConversation + "/read"), employee.email(), null, "can_conversation_read").andExpect(status().isNoContent());
		world.send(post(staffConversation + "/read"), world.employee(free).email(), null, "can_conversation_read").andExpect(status().isForbidden());
		world.send(post("/api/v1/guardians/me/conversations/" + conversation + "/read"), parent.email(), null, "can_guardian_read_children").andExpect(status().isNoContent());
		world.send(post("/api/v1/guardians/me/conversations/" + conversation + "/read"), world.guardian(world.student(school)).email(), null, "can_guardian_read_children")
			.andExpect(status().isNotFound());
		world.send(post("/api/v1/me/announcements/" + announcement + "/read"), employee.email(), null, "can_communication_read_self").andExpect(status().isNoContent());
		world.send(post(staffConversation + "/messages"), employee.email(), "{\"body\":\"x\"}", "can_conversation_reply").andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("SUBSCRIPTION_READ_ONLY"));
		world.send(post("/api/v1/guardians/me/conversations/" + conversation + "/messages"), parent.email(), "{\"body\":\"x\"}", "can_guardian_read_children")
			.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SUBSCRIPTION_READ_ONLY"));
		world.send(post("/api/v1/guardians/me/conversations"), parent.email(), "{\"establishmentId\":\"" + school.id() + "\",\"studentId\":\"" + child
			+ "\",\"subject\":\"a\",\"body\":\"x\"}", "can_guardian_read_children").andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("SUBSCRIPTION_READ_ONLY"));
		world.send(get("/api/v1/guardians/me/conversations"), parent.email(), null, "can_guardian_read_children").andExpect(status().isOk());
		world.send(put(school.yearUrl() + "/remote-sessions/" + UUID.randomUUID() + "/participation"), ADMIN, "{}", "can_remote_session_attendance_write")
			.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SUBSCRIPTION_READ_ONLY"));
		world.send(post(school.url() + "/announcements"), world.employee(free).email(), "{}", "can_announcement_create")
			.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").doesNotExist());

		write(free).andExpect(status().isCreated());
		view(free).andExpect(jsonPath("$.subscription").value(nullValue())).andExpect(jsonPath("$.invoices", hasSize(0)))
			.andExpect(jsonPath("$.readOnly").value(false)).andExpect(jsonPath("$.dueSoon").value(false));
	}

	@Test
	void theOperatorCanStillCloseAndReopenAReadOnlySchool() throws Exception {
		School school = world.school();
		String id = subscribe(school, clock.today().plusDays(30), "");
		admin("/subscriptions/" + id + "/suspend", reason()).andExpect(status().isOk());
		world.send(patch(school.url()), ADMIN, "{\"name\":\"Autre nom\"}", "can_establishment_update")
			.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SUBSCRIPTION_READ_ONLY"));
		world.send(delete(school.url()), ADMIN, null, "can_establishment_delete").andExpect(status().is2xxSuccessful());
		world.send(post(school.url() + "/reactivation"), ADMIN, null, "can_establishment_delete").andExpect(status().isOk());
		write(school).andExpect(status().isForbidden());
	}

	@Test
	void invoicesAreNumberedOnceEachUnderConcurrencyAndCanBeReissued() throws Exception {
		var schools = IntStream.range(0, 8).mapToObj(index -> world.school()).toList();
		try (var pool = Executors.newFixedThreadPool(8)) {
			var tasks = schools.stream().<Callable<Integer>>map(school -> () -> createSubscription(school, null, "").andReturn().getResponse().getStatus()).toList();
			for (var result : pool.invokeAll(tasks)) {
				assertEquals(201, result.get());
			}
		}
		assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) - COUNT(DISTINCT invoice_number) FROM saas_invoices", Integer.class));
		String id = jdbc.queryForObject("SELECT id FROM saas_subscriptions WHERE establishment_id = ?", UUID.class, schools.getFirst().id()).toString();
		invoices(id).andExpect(jsonPath("$[0].number", matchesPattern("SAAS-" + clock.today().getYear() + "-\\d{6}")));
		String first = lastInvoice(id);
		admin("/invoices/" + first + "/cancel", reason()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
		pay(first, "100").andExpect(status().isConflict());
		admin("/subscriptions/" + id + "/invoices", null).andExpect(status().isCreated()).andExpect(jsonPath("$.periodStart").value(clock.today().toString()));
		invoices(id).andExpect(jsonPath("$", hasSize(2)));

		try (var pool = Executors.newFixedThreadPool(2)) {
			School raced = world.school();
			var statuses = pool.invokeAll(java.util.Collections.nCopies(2, (Callable<Integer>) () -> createSubscription(raced, null, "").andReturn().getResponse().getStatus()));
			assertEquals(java.util.Set.of(201, 409), java.util.Set.of(statuses.get(0).get(), statuses.get(1).get()));
		}
	}

	@Test
	void aPaymentIsRecordedOncePerIdempotencyKey() throws Exception {
		String id = subscribe(world.school(), null, "");
		String invoice = lastInvoice(id);
		for (String key : new String[] {null, " ", "k".repeat(101)}) {
			pay(invoice, "100", key).andExpect(status().isBadRequest());
		}
		String key = "k".repeat(64) + UUID.randomUUID();
		String first = pay(invoice, "100", key).andExpect(status().isCreated()).andExpect(jsonPath("$.balance").value(0))
			.andReturn().getResponse().getContentAsString();
		int events = events(id);
		// Le solde est nul : le rejeu passe avant le contrôle de surpaiement.
		assertEquals(first, pay(invoice, "100.00", key).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
		assertEquals(events, events(id));
		String today = clock.today().toString();
		for (String changed : new String[] {
			"{\"amount\":99,\"method\":\"BANK_TRANSFER\",\"reference\":\"R1\",\"paidOn\":\"" + today + "\"}",
			"{\"amount\":100,\"method\":\"CASH\",\"reference\":\"R1\",\"paidOn\":\"" + today + "\"}",
			"{\"amount\":100,\"method\":\"BANK_TRANSFER\",\"paidOn\":\"" + today + "\"}",
			"{\"amount\":100,\"method\":\"BANK_TRANSFER\",\"reference\":\"R1\",\"paidOn\":\"" + clock.today().minusDays(1) + "\"}"}) {
			pay(invoice, changed, key, ADMIN).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
		}
		String other = lastInvoice(subscribe(world.school(), null, ""));
		pay(other, "100", key).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
		assertEquals(1, payments(invoice) + payments(other));

		// Après annulation, la même clé ne recrée pas le paiement ; une nouvelle clé le permet.
		admin("/payments/" + JsonPath.read(first, "$.payments[0].id") + "/reversal", reason()).andExpect(status().isOk());
		pay(invoice, "100", key).andExpect(status().isCreated()).andExpect(jsonPath("$.balance").value(100)).andExpect(jsonPath("$.payments", hasSize(1)));
		pay(invoice, "100").andExpect(status().isCreated()).andExpect(jsonPath("$.payments", hasSize(2)));
	}

	@Test
	void concurrentRequestsWithTheSameKeyRecordASinglePayment() throws Exception {
		try (var pool = Executors.newFixedThreadPool(2)) {
			String invoice = lastInvoice(subscribe(world.school(), null, ""));
			var replayed = pool.invokeAll(java.util.Collections.nCopies(2, (Callable<Integer>) () -> pay(invoice, "40", "same-invoice").andReturn().getResponse().getStatus()));
			assertEquals(java.util.List.of(201, 201), java.util.List.of(replayed.get(0).get(), replayed.get(1).get()));
			assertEquals(1, payments(invoice));

			for (int round = 0; round < 5; round++) {
				String key = "two-invoices-" + round;
				String left = lastInvoice(subscribe(world.school(), null, ""));
				String right = lastInvoice(subscribe(world.school(), null, ""));
				var statuses = pool.invokeAll(java.util.stream.Stream.of(left, right)
					.<Callable<Integer>>map(item -> () -> pay(item, "40", key).andReturn().getResponse().getStatus()).toList());
				assertEquals(java.util.Set.of(201, 409), java.util.Set.of(statuses.get(0).get(), statuses.get(1).get()));
				assertEquals(1, payments(left) + payments(right));
			}
		}
	}

	private int payments(String invoice) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM saas_payments WHERE invoice_id = ?", Integer.class, UUID.fromString(invoice));
	}

	@Test
	void platformOperationsRequireTheirPermissionAndThePlatformScope() throws Exception {
		School school = world.school();
		Person employee = world.employee(school);
		String id = subscribe(school, null, "");
		for (String path : new String[] {"/api/v1/admin/subscriptions", "/api/v1/admin/subscriptions/" + id + "/invoices", "/api/v1/admin/subscriptions/" + id + "/events"}) {
			world.send(get(path), ADMIN, null, "can_subscription_read").andExpect(status().isForbidden());
			world.send(get(path), employee.email(), null, PLATFORM).andExpect(status().isForbidden());
			world.send(get(path), ADMIN, null, PLATFORM).andExpect(status().isOk());
		}
		world.send(get("/api/v1/admin/subscriptions?status=PENDING_PAYMENT&size=100"), ADMIN, null, PLATFORM).andExpect(jsonPath("$.content[*].id", hasItem(id)));
		pay(lastInvoice(id), "{\"amount\":100,\"method\":\"CASH\",\"paidOn\":\"" + clock.today() + "\"}", "foreign-operator", employee.email())
			.andExpect(status().isForbidden());
		world.send(get(school.url() + "/subscription"), employee.email(), null, "can_subscription_read").andExpect(status().isOk());
		world.send(get(world.school().url() + "/subscription"), employee.email(), null, "can_subscription_read").andExpect(status().isForbidden());
		pay(lastInvoice(id), "0.001").andExpect(status().isBadRequest());
		pay(lastInvoice(id), "{\"amount\":1,\"method\":\"CASH\",\"paidOn\":\"" + clock.today().plusDays(1) + "\"}", "future", ADMIN).andExpect(status().isBadRequest());
		assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM security_role_permissions rp JOIN security_roles r ON r.id = rp.role_id JOIN security_permissions p ON p.id = rp.permission_id "
			+ "WHERE r.code NOT IN ('ADMIN', 'PLATFORM_TECHNICAL_ADMIN') AND p.code IN ('can_subscription_read_all','can_subscription_create','can_subscription_update','can_saas_invoice_create','can_saas_payment_record')", Integer.class));
	}

	/** Passe la tâche deux fois : la seconde ne doit rien ajouter à l'historique. */
	private void transition(String id, String expected) {
		scheduler.applyDueTransitions();
		assertEquals(expected, storedStatus(id));
		int events = events(id);
		scheduler.applyDueTransitions();
		assertEquals(events, events(id));
	}

	private int events(String id) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM saas_subscription_events WHERE subscription_id = ?", Integer.class, UUID.fromString(id));
	}

	private boolean licensed(School school) {
		return context.getBean(LicenseApplicationService.class).canAccessFeature(school.id(), LicenseFeature.STUDENT_RECORDS, Instant.now());
	}
}
