package com.galactique.gestionecole.security.infrastructure.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.galactique.gestionecole.security.domain.SecurityAccountProvisioner;
import com.jayway.jsonpath.JsonPath;
import com.zaxxer.hikari.HikariDataSource;
import com.galactique.gestionecole.support.MailMessages;
import jakarta.mail.internet.MimeMessage;

/** Mot de passe oublié, reprise de session et limites par adresse. */
@SpringBootTest(properties = {"management.health.mail.enabled=false",
	"app.security.login.max-failures=3", "app.security.login.max-failures-per-login=8",
	"app.security.login.max-failures-per-address=6", "app.security.public-requests.max-per-address-per-hour=2",
	"spring.datasource.url=jdbc:h2:mem:account_access;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
@ActiveProfiles("local")
class AccountAccessTests {
	private static final String PASSWORD = "first-password-21";
	private static final String NEW_PASSWORD = "second-password-22";

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired SecurityAccountProvisioner accounts;
	@Autowired HikariDataSource dataSource;
	@MockitoBean JavaMailSender mailSender;

	@org.junit.jupiter.api.BeforeEach
	void createRealMessages() { MailMessages.createRealMessages(mailSender); }

	@Test
	void aForgottenPasswordIsReplacedOnceAndClosesEverySession() throws Exception {
		String email = account();
		String refresh = refreshToken(login(email, PASSWORD, null).andExpect(status().isOk()));
		var connections = new AtomicInteger(-1);
		doAnswer(call -> {
			connections.set(dataSource.getHikariPoolMXBean().getActiveConnections());
			return null;
		}).when(mailSender).send(any(MimeMessage.class));
		request(" " + email.toUpperCase() + " ").andExpect(status().isBadRequest());
		request(email.toUpperCase()).andExpect(status().isAccepted());
		String token = lastToken();
		assertEquals(0, connections.get(), "aucune connexion ne doit être tenue pendant l'envoi");
		assertFalse(jdbc.queryForList("SELECT token_hash FROM password_resets", String.class).contains(token));

		confirm(token, "court").andExpect(status().isBadRequest());
		confirm("inconnu", NEW_PASSWORD).andExpect(status().isUnauthorized());
		confirm(token, NEW_PASSWORD).andExpect(status().isNoContent());
		confirm(token, NEW_PASSWORD).andExpect(status().isUnauthorized());
		refresh(refresh).andExpect(status().isUnauthorized());
		login(email, PASSWORD, null).andExpect(status().isUnauthorized());
		login(email, NEW_PASSWORD, null).andExpect(status().isOk());
	}

	@Test
	void unknownOrClosedAccountsGetTheSameAnswerWithoutAnyMail() throws Exception {
		String closed = account();
		jdbc.update("UPDATE security_user_accounts SET enabled = FALSE WHERE username = ?", closed);
		request("personne-" + UUID.randomUUID() + "@example.org").andExpect(status().isAccepted());
		request(closed).andExpect(status().isAccepted());
		verify(mailSender, after(500).never()).send(any(MimeMessage.class));
	}

	@Test
	void aLinkStopsWorkingWhenItExpiresOrWhenTheAccountChangesAddress() throws Exception {
		String email = account();
		request(email);
		String expired = lastToken();
		jdbc.update("UPDATE password_resets SET expires_at = ? WHERE email = ?", Timestamp.from(Instant.now().minusSeconds(1)), email);
		confirm(expired, NEW_PASSWORD).andExpect(status().isUnauthorized());
		clearInvocations(mailSender);
		request(email);
		String moved = lastToken();
		jdbc.update("UPDATE security_user_accounts SET username = ? WHERE username = ?", "nouveau-" + email, email);
		confirm(moved, NEW_PASSWORD).andExpect(status().isUnauthorized());
	}

	@Test
	void repeatedRequestsStopSendingMailAndAFailedMailDoesNotCount() throws Exception {
		String email = account();
		doThrow(new MailSendException("panne")).when(mailSender).send(any(MimeMessage.class));
		request(email).andExpect(status().isAccepted());
		verify(mailSender, timeout(5000)).send(any(MimeMessage.class));
		for (int attempt = 0; attempt < 100 && resets(email) > 0; attempt++) { Thread.sleep(20); }
		assertEquals(0, resets(email));
		org.mockito.Mockito.reset(mailSender);
		createRealMessages();
		for (int sent = 1; sent <= 3; sent++) {
			request(email);
			verify(mailSender, timeout(5000).times(sent)).send(any(MimeMessage.class));
		}
		request(email).andExpect(status().isAccepted());
		verify(mailSender, after(500).times(3)).send(any(MimeMessage.class));
	}

	@Test
	void aLostRefreshResponseCanBeRetriedButALogoutStaysFinal() throws Exception {
		String email = account();
		String first = refreshToken(login(email, PASSWORD, null));
		String lost = refreshToken(refresh(first).andExpect(status().isOk()));
		String retried = refreshToken(refresh(first).andExpect(status().isOk()));
		refresh(lost).andExpect(status().isOk());
		mvc.perform(post("/api/v1/logout").contentType(MediaType.APPLICATION_JSON).content("{\"refreshToken\":\"" + retried + "\"}"))
			.andExpect(status().isNoContent());
		refresh(first).andExpect(status().isUnauthorized());
		refresh(retried).andExpect(status().isUnauthorized());
	}

	@Test
	void anAttackerBlocksItsOwnAddressNotTheOwnerOfTheAccount() throws Exception {
		String email = account();
		for (int attempt = 0; attempt < 3; attempt++) {
			login(email, "faux", "203.0.113.10").andExpect(status().isUnauthorized());
		}
		login(email, PASSWORD, "203.0.113.10").andExpect(status().isTooManyRequests()).andExpect(header().exists("Retry-After"));
		login(email, PASSWORD, "203.0.113.11").andExpect(status().isOk());

		// Une adresse qui parcourt des identifiants est bloquée pour tous.
		for (int attempt = 0; attempt < 3; attempt++) {
			login("autre-" + attempt + "@example.org", "faux", "203.0.113.10").andExpect(status().isUnauthorized());
		}
		login(account(), PASSWORD, "203.0.113.10").andExpect(status().isTooManyRequests());

		// Des essais répartis sur de nombreuses adresses atteignent le plafond de l'identifiant.
		String target = account();
		for (int address = 0; address < 8; address++) {
			login(target, "faux", "198.51.100." + address).andExpect(status().isUnauthorized());
		}
		login(target, PASSWORD, "198.51.100.99").andExpect(status().isTooManyRequests());
	}

	@Test
	void publicMailRequestsAreLimitedPerAddress() throws Exception {
		for (String route : new String[] {"/api/v1/password-resets", "/api/v1/parent-registrations"}) {
			String body = "{\"email\":\"x-" + UUID.randomUUID() + "@example.org\",\"firstName\":\"A\",\"lastName\":\"B\",\"phone\":\"+237 611 22 33 44\"}";
			for (int attempt = 0; attempt < 2; attempt++) {
				send(route, body, "203.0.113.50").andExpect(status().isAccepted());
			}
			send(route, body, "203.0.113.50").andExpect(status().isTooManyRequests()).andExpect(header().exists("Retry-After"));
			send(route, body, "203.0.113.51").andExpect(status().isAccepted());
		}
	}

	private String account() {
		String email = "acces-" + UUID.randomUUID() + "@example.org";
		accounts.createEmployeeAccount(email, PASSWORD, Set.of("STAFF"));
		return email;
	}

	private int resets(String email) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM password_resets WHERE email = ?", Integer.class, email);
	}

	private String lastToken() {
		var captor = ArgumentCaptor.forClass(MimeMessage.class);
		verify(mailSender, timeout(5000).atLeastOnce()).send(captor.capture());
		String text = MailMessages.text(captor.getValue());
		assertTrue(text.contains("/reset-password#token="), text);
		return text.split("token=")[1].split("\\s")[0];
	}

	private ResultActions request(String email) throws Exception {
		return send("/api/v1/password-resets", "{\"email\":\"" + email + "\"}", null);
	}

	private ResultActions confirm(String token, String password) throws Exception {
		return send("/api/v1/password-resets/confirm", "{\"token\":\"" + token + "\",\"password\":\"" + password + "\"}", null);
	}

	private ResultActions login(String login, String password, String address) throws Exception {
		return send("/api/v1/login", "{\"login\":\"" + login + "\",\"password\":\"" + password + "\"}", address);
	}

	private ResultActions refresh(String token) throws Exception {
		return send("/api/v1/refresh", "{\"refreshToken\":\"" + token + "\"}", null);
	}

	private ResultActions send(String route, String json, String address) throws Exception {
		return mvc.perform(post(route).contentType(MediaType.APPLICATION_JSON).content(json).with(request -> {
			if (address != null) { request.setRemoteAddr(address); }
			return request;
		}));
	}

	private static String refreshToken(ResultActions actions) throws Exception {
		return JsonPath.read(actions.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8), "$.refreshToken");
	}
}
