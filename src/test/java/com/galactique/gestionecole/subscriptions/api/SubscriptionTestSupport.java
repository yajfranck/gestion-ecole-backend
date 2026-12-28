package com.galactique.gestionecole.subscriptions.api;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;

import com.galactique.gestionecole.subscriptions.application.SubscriptionTransitionScheduler;
import com.galactique.gestionecole.support.SchoolWorld;
import com.galactique.gestionecole.support.SchoolWorld.MutableClock;
import com.galactique.gestionecole.support.SchoolWorld.School;
import com.jayway.jsonpath.JsonPath;
import com.galactique.gestionecole.support.MailMessages;

@SpringBootTest(properties = {"management.health.mail.enabled=false", "app.subscriptions.transitions.initial-delay-ms=86400000",
	"spring.datasource.url=jdbc:h2:mem:subscription_tests;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
@ActiveProfiles("local")
@Import(SubscriptionTestSupport.TestClock.class)
abstract class SubscriptionTestSupport {
	static final String ADMIN = "admin-tech";
	static final String OFFER = "c51d6db7-309f-4e85-b884-000000000001";
	static final String[] PLATFORM = {"can_subscription_read_all", "can_subscription_create", "can_subscription_update",
		"can_saas_invoice_create", "can_saas_payment_record"};

	@TestConfiguration
	static class TestClock {
		@Bean
		@Primary
		MutableClock subscriptionTestClock() {
			return new MutableClock();
		}
	}

	@Autowired ApplicationContext context;
	@Autowired JdbcTemplate jdbc;
	@Autowired SubscriptionTransitionScheduler scheduler;
	@MockitoBean JavaMailSender mailSender;

	@org.junit.jupiter.api.BeforeEach
	void createRealMessages() { MailMessages.createRealMessages(mailSender); }
	SchoolWorld world;
	MutableClock clock;

	@BeforeEach
	void setUpWorld() {
		world = new SchoolWorld(context);
		clock = (MutableClock) context.getBean(Clock.class);
	}

	/** Trente jours d'essai éventuels, sept jours pour payer et cinq de tolérance, prix de 100 XAF par mois. */
	String subscribe(School school, LocalDate trialEndsOn, String quotas) throws Exception {
		return JsonPath.read(createSubscription(school, trialEndsOn, quotas).andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString(), "$.id");
	}

	ResultActions createSubscription(School school, LocalDate trialEndsOn, String quotas) throws Exception {
		return admin("/establishments/" + school.id() + "/subscriptions", "{\"offerId\":\"" + OFFER
			+ "\",\"price\":100,\"currency\":\"XAF\",\"billingPeriod\":\"MONTHLY\",\"startsOn\":\"" + clock.today() + "\""
			+ (trialEndsOn == null ? "" : ",\"trialEndsOn\":\"" + trialEndsOn + "\"")
			+ ",\"graceDays\":5,\"paymentTermDays\":7" + quotas + "}");
	}

	ResultActions admin(String path, String json) throws Exception {
		return world.send(post("/api/v1/admin" + path), ADMIN, json, PLATFORM);
	}

	ResultActions pay(String invoice, String amount) throws Exception {
		return pay(invoice, amount, UUID.randomUUID().toString());
	}

	/** Sans en-tête d'idempotence si {@code key} est nul. */
	ResultActions pay(String invoice, String amount, String key) throws Exception {
		return pay(invoice, "{\"amount\":" + amount + ",\"method\":\"BANK_TRANSFER\",\"reference\":\"R1\",\"paidOn\":\"" + clock.today() + "\"}", key, ADMIN);
	}

	ResultActions pay(String invoice, String json, String key, String username) throws Exception {
		var request = post("/api/v1/admin/invoices/" + invoice + "/payments");
		return world.send(key == null ? request : request.header("Idempotency-Key", key), username, json, PLATFORM);
	}

	ResultActions invoices(String subscription) throws Exception {
		return world.send(get("/api/v1/admin/subscriptions/" + subscription + "/invoices"), ADMIN, null, PLATFORM).andExpect(status().isOk());
	}

	String lastInvoice(String subscription) {
		return jdbc.queryForList("SELECT id FROM saas_invoices WHERE subscription_id = ? ORDER BY period_start DESC, invoice_number DESC", UUID.class,
			UUID.fromString(subscription)).getFirst().toString();
	}

	ResultActions view(School school) throws Exception {
		return world.send(get(school.url() + "/subscription"), ADMIN, null, "can_subscription_read").andExpect(status().isOk());
	}

	String storedStatus(String subscription) {
		return jdbc.queryForObject("SELECT status FROM saas_subscriptions WHERE id = ?", String.class, UUID.fromString(subscription));
	}

	/** Écriture ordinaire du personnel, utilisée pour constater la lecture seule. */
	ResultActions write(School school) throws Exception {
		return world.send(post(school.url() + "/announcements"), ADMIN, "{\"title\":\"a\",\"body\":\"x\",\"audience\":\"STAFF\"}", "can_announcement_create");
	}

	static String reason() {
		return "{\"reason\":\"Motif\"}";
	}
}
