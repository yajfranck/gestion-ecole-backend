package com.galactique.gestionecole.audit.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.galactique.gestionecole.audit.domain.AuditEventRepository;
import com.galactique.gestionecole.establishments.domain.Establishment;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.support.LicensedEstablishmentFixture;
import com.jayway.jsonpath.JsonPath;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:audit_event_tests;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("local")
class AuditEventControllerTests {
	private static final String READ = "can_audit_event_read";
	private static final String PLATFORM_READ = "can_platform_audit_event_read";

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired EstablishmentRepository schools;
	@Autowired LicenseApplicationService licenses;
	@MockitoSpyBean AuditEventRepository events;

	private Establishment school;
	private String students;

	@BeforeEach
	void prepare() {
		jdbc.update("DELETE FROM audit_events");
		school = LicensedEstablishmentFixture.create(schools, licenses, "AUD-" + UUID.randomUUID().toString().substring(0, 8), "Audit School");
		students = "/api/v1/establishments/" + school.id() + "/students";
	}

	@Test
	void aWriteIsJournaledWithoutAnyTypedValue() throws Exception {
		var created = send(post(students), "{\"firstName\":\"Zorglub\",\"lastName\":\"Fantasio\"}", "can_student_create")
			.andExpect(status().isCreated()).andReturn().getResponse();
		String student = JsonPath.read(created.getContentAsString(), "$.id");
		send(delete(students + "/" + student + "?note=Zorglub"), null, "can_student_delete").andExpect(status().isNoContent());

		send(get(auditUrl()), null, READ).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2))
			.andExpect(jsonPath("$.content[0].action").value("STUDENT_DELETE"))
			.andExpect(jsonPath("$.content[0].resourceId").value(student))
			.andExpect(jsonPath("$.content[0].route").value("/api/v1/establishments/{establishmentId}/students/{studentId}"))
			.andExpect(jsonPath("$.content[1].action").value("STUDENT_CREATE"))
			.andExpect(jsonPath("$.content[1].method").value("POST")).andExpect(jsonPath("$.content[1].status").value(201))
			.andExpect(jsonPath("$.content[1].outcome").value("SUCCESS")).andExpect(jsonPath("$.content[1].actor").value("admin-tech"))
			.andExpect(jsonPath("$.content[1].resourceId").value(nullValue()))
			.andExpect(jsonPath("$.content[1].establishmentName").value("Audit School"))
			.andExpect(jsonPath("$.content[1].requestId").value(created.getHeader("X-Request-Id")));
		assertThat(journal()).doesNotContainIgnoringCase("zorglub").doesNotContainIgnoringCase("fantasio");
	}

	@Test
	void refusedAndRejectedWritesAreJournaledAndReadsAreNot() throws Exception {
		send(post(students), "{\"firstName\":\"Zorglub\",\"lastName\":\"Test\"}", "can_student_read").andExpect(status().isForbidden());
		send(post(students), "{\"firstName\":\"\"}", "can_student_create").andExpect(status().isBadRequest());
		send(delete(students + "/Zorglub"), null, "can_student_delete").andExpect(status().isBadRequest());
		send(get(students), null, "can_student_read").andExpect(status().isOk());

		assertThat(jdbc.queryForList("SELECT action, http_status, outcome FROM audit_events ORDER BY http_status DESC, action"))
			.extracting(row -> row.get("action") + " " + row.get("http_status") + " " + row.get("outcome"))
			.containsExactly("STUDENT_CREATE 403 DENIED", "STUDENT_CREATE 400 FAILED", "STUDENT_DELETE 400 FAILED");
		assertThat(journal()).doesNotContain("Zorglub");
	}

	@Test
	void aFailedOperationIsKeptAlthoughItsTransactionIsRolledBack() throws Exception {
		send(patch(students + "/" + UUID.randomUUID()), "{\"firstName\":\"Ada\",\"lastName\":\"Test\"}", "can_student_update")
			.andExpect(status().isNotFound());
		assertThat(jdbc.queryForObject("SELECT outcome FROM audit_events", String.class)).isEqualTo("FAILED");
	}

	@Test
	void connectionsAreJournaledAndAFailedLoginNeverKeepsTheTypedIdentifier() throws Exception {
		login("admin-tech", "mauvais-secret").andExpect(status().isUnauthorized());
		String session = login("admin-tech", "admin-tech26").andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		send(post("/api/v1/logout"), "{\"refreshToken\":\"" + JsonPath.read(session, "$.refreshToken") + "\"}").andExpect(status().isNoContent());
		for (int attempt = 0; attempt < 20; attempt++) {
			login("inconnu-saisi@example.test", "mauvais-secret");
		}
		login("inconnu-saisi@example.test", "mauvais-secret").andExpect(status().isTooManyRequests());

		assertThat(jdbc.queryForList("SELECT actor FROM audit_events WHERE action IN ('LOGIN_SUCCEEDED', 'LOGOUT')", String.class))
			.containsExactly("admin-tech", "admin-tech");
		List<Map<String, Object>> refused = jdbc.queryForList(
			"SELECT DISTINCT action, actor, outcome FROM audit_events WHERE action IN ('LOGIN_FAILED', 'LOGIN_BLOCKED')");
		assertThat(refused).hasSize(2).allSatisfy(row -> {
			assertThat(row.get("actor")).isNull();
			assertThat(row.get("outcome")).isEqualTo("DENIED");
		});
		assertThat(journal()).doesNotContain("inconnu-saisi").doesNotContain("secret");
		send(get("/api/v1/admin/audit-events?action=LOGIN_BLOCKED"), null, PLATFORM_READ).andExpect(status().isOk())
			.andExpect(jsonPath("$.content[0].establishmentId").value(nullValue()));
	}

	@Test
	void aJournalFailureDoesNotCancelTheOperation() throws Exception {
		doThrow(new DataAccessResourceFailureException("journal unavailable")).when(events).add(any());
		send(post(students), "{\"firstName\":\"Ada\",\"lastName\":\"Test\"}", "can_student_create").andExpect(status().isCreated());
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM students WHERE establishment_id = ?", Integer.class, school.id())).isOne();
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_events", Integer.class)).isZero();
	}

	@Test
	void filtersAndPaginationAreAppliedMostRecentFirst() throws Exception {
		// Minuit à Douala, fuseau par défaut du journal, correspond à 23 h UTC la veille.
		insert("2030-01-01T22:59:59Z", "ada@example.test", "STUDENT_CREATE", "SUCCESS", 201);
		insert("2030-01-01T23:00:00Z", "ada@example.test", "STUDENT_UPDATE", "DENIED", 403);
		insert("2030-01-02T22:59:59Z", "bob_x@example.test", "STUDENT_UPDATE", "SUCCESS", 200);
		insert("2030-01-02T23:00:00Z", "bobax@example.test", "STUDENT_UPDATE", "SUCCESS", 200);

		expectTotal("", 4);
		expectTotal("from=2030-01-02&to=2030-01-02", 2);
		expectTotal("from=2030-01-03", 1);
		expectTotal("actor=ADA", 2);
		expectTotal("actor=bob_x", 1);
		expectTotal("action=student_update&outcome=SUCCESS", 2);
		send(get(auditUrl() + "?page=1&size=3"), null, READ).andExpect(jsonPath("$.content", hasSize(1)))
			.andExpect(jsonPath("$.content[0].occurredAt").value("2030-01-01T22:59:59Z")).andExpect(jsonPath("$.last").value(true))
			.andExpect(jsonPath("$.timeZone").value("Africa/Douala"));
		for (String invalid : List.of("size=101", "size=0", "page=-1", "from=2030-01-03&to=2030-01-02", "from=hier", "outcome=OTHER")) {
			send(get(auditUrl() + "?" + invalid), null, READ).andExpect(status().isBadRequest());
		}
	}

	@Test
	void eachViewRequiresItsPermissionAndScope() throws Exception {
		insert("2030-01-01T10:00:00Z", "ada@example.test", "STUDENT_CREATE", "SUCCESS", 201);
		var other = LicensedEstablishmentFixture.create(schools, licenses, "AUD-" + UUID.randomUUID().toString().substring(0, 8), "Other School");
		send(get("/api/v1/establishments/" + other.id() + "/audit-events"), null, READ).andExpect(jsonPath("$.totalElements").value(0));
		send(get(auditUrl()), null, "can_student_read").andExpect(status().isForbidden());
		send(get("/api/v1/admin/audit-events"), null, READ).andExpect(status().isForbidden());
		send(get("/api/v1/admin/audit-events?establishmentId=" + school.id()), null, PLATFORM_READ)
			.andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
		// Un compte sans rattachement à l'école ni portée plateforme reste refusé malgré la permission.
		mvc.perform(get(auditUrl()).with(user("stranger").authorities(new SimpleGrantedAuthority(READ)))).andExpect(status().isForbidden());
		mvc.perform(get("/api/v1/admin/audit-events").with(user("stranger").authorities(new SimpleGrantedAuthority(PLATFORM_READ))))
			.andExpect(status().isForbidden());
	}

	private String auditUrl() {
		return "/api/v1/establishments/" + school.id() + "/audit-events";
	}

	private void expectTotal(String filters, int expected) throws Exception {
		send(get(auditUrl() + "?" + filters), null, READ).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(expected));
	}

	private void insert(String at, String actor, String action, String outcome, int status) {
		jdbc.update("""
			INSERT INTO audit_events (id, occurred_at, establishment_id, actor, action, http_method, route, http_status, outcome, request_id)
			VALUES (?, ?, ?, ?, ?, 'POST', '/api/v1/test', ?, ?, 'request')
			""", UUID.randomUUID(), Timestamp.from(Instant.parse(at)), school.id(), actor, action, status, outcome);
	}

	/** Toutes les colonnes de toutes les lignes, pour chercher une fuite. */
	private String journal() {
		return jdbc.queryForList("SELECT * FROM audit_events").toString();
	}

	private ResultActions login(String login, String password) throws Exception {
		return mvc.perform(post("/api/v1/login").contentType(MediaType.APPLICATION_JSON)
			.content("{\"login\":\"" + login + "\",\"password\":\"" + password + "\"}"));
	}

	private ResultActions send(MockHttpServletRequestBuilder request, String body, String... permissions) throws Exception {
		request.with(user("admin-tech").authorities(Arrays.stream(permissions).map(SimpleGrantedAuthority::new).toList()));
		return mvc.perform(body == null ? request : request.contentType(MediaType.APPLICATION_JSON).content(body));
	}
}
