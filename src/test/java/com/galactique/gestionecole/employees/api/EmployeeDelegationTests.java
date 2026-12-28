package com.galactique.gestionecole.employees.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.galactique.gestionecole.employees.domain.EmployeeRepository;
import com.galactique.gestionecole.positions.domain.PositionRepository;
import com.galactique.gestionecole.security.domain.SecurityAccountProvisioner;
import com.galactique.gestionecole.security.infrastructure.jwt.JwtTokenService;
import com.galactique.gestionecole.support.SchoolWorld;
import com.galactique.gestionecole.support.SchoolWorld.School;
import com.jayway.jsonpath.JsonPath;
import com.zaxxer.hikari.HikariDataSource;
import com.galactique.gestionecole.support.MailMessages;
import jakarta.mail.internet.MimeMessage;

/** Avec de vrais jetons : un gestionnaire du personnel ne peut ni devenir administrateur, ni en nommer un. */
@SpringBootTest(properties = {"management.health.mail.enabled=false",
	"spring.datasource.url=jdbc:h2:mem:employee_delegation;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
@ActiveProfiles("local")
class EmployeeDelegationTests {
	private record Member(UUID id, String email, UUID positionId) { }

	@Autowired ApplicationContext context;
	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired JwtTokenService tokens;
	@Autowired PositionRepository positions;
	@Autowired EmployeeRepository employees;
	@Autowired SecurityAccountProvisioner accounts;
	@Autowired HikariDataSource dataSource;
	@MockitoBean JavaMailSender mailSender;

	@org.junit.jupiter.api.BeforeEach
	void createRealMessages() { MailMessages.createRealMessages(mailSender); }
	School school;
	Member admin;
	Member manager;
	UUID administratorPosition;

	@BeforeEach
	void setUp() throws Exception {
		school = new SchoolWorld(context).school();
		admin = member("ESTABLISHMENT_ADMIN");
		administratorPosition = admin.positionId();
		// Rôle créé par l'administrateur de l'école, qui peut transmettre tous les droits de l'école.
		manager = member(role(admin, "can_employee_create", "can_employee_update", "can_employee_read", "can_position_create",
			"can_position_assign_roles", "can_role_create", "can_role_update").andExpect(status().isCreated()));
	}

	@Test
	void aManagerCannotReachTheAdministratorRoleByAnyPath() throws Exception {
		refused(send(patch(url(manager)), manager, "{\"positionId\":\"" + administratorPosition + "\"}"));
		refused(send(put(school.url() + "/positions/" + manager.positionId() + "/roles"), manager, "{\"roleCodes\":[\"ESTABLISHMENT_ADMIN\"]}"));
		refused(send(post(school.url() + "/positions"), manager, "{\"name\":\"Bis\",\"roleCodes\":[\"ESTABLISHMENT_ADMIN\"]}"));
		refused(invite(manager, administratorPosition));
		refused(send(patch(url(member("STAFF"))), manager, "{\"positionId\":\"" + administratorPosition + "\"}"));
		refused(role(manager, "can_employee_create", "can_employee_assign_roles"));
		// Prendre l'adresse d'un compte reviendrait à recevoir son lien de réinitialisation.
		refused(send(patch(url(admin)), manager, "{\"email\":\"pris-" + UUID.randomUUID() + "@example.org\"}"));
		assertEquals(Set.of("ESTABLISHMENT_ADMIN"), employees.findById(admin.id()).orElseThrow().roleCodes());
	}

	@Test
	void aManagerCannotGiveItselfAnOrdinaryRightItDoesNotHold() throws Exception {
		String cashier = roleCode(role(admin, "can_tuition_read").andExpect(status().isCreated()));
		UUID position = positions.save(school.id(), "Caisse " + UUID.randomUUID(), Set.of(cashier)).id();
		refused(send(patch(url(manager)), manager, "{\"positionId\":\"" + position + "\"}"));
		refused(send(put(school.url() + "/positions/" + manager.positionId() + "/roles"), manager, "{\"roleCodes\":[\"" + cashier + "\"]}"));
		// Recruter sur un poste existant reste son métier.
		invite(manager, position).andExpect(status().isCreated());
	}

	@Test
	void anExistingRoleCanBeEditedWithoutAddingRights() throws Exception {
		String code = roleCode(role(admin, "can_tuition_read", "can_employee_read").andExpect(status().isCreated()));
		String url = school.url() + "/roles/" + code;
		send(put(url), manager, "{\"name\":\"Renommé\",\"permissionCodes\":[\"can_tuition_read\"]}").andExpect(status().isOk());
		send(put(url), manager, "{\"name\":\"Renommé\",\"permissionCodes\":[\"can_tuition_read\",\"can_employee_read\"]}").andExpect(status().isOk());
		refused(send(put(url), manager, "{\"name\":\"Renommé\",\"permissionCodes\":[\"can_tuition_read\",\"can_student_read\"]}"));
	}

	@Test
	void theSchoolAdministratorKeepsAppointingOthers() throws Exception {
		invite(admin, administratorPosition).andExpect(status().isCreated());
		send(patch(url(manager)), admin, "{\"positionId\":\"" + administratorPosition + "\"}").andExpect(status().isOk());
	}

	@Test
	void anInvitationIsSentWithoutHoldingAnyConnectionAndItsFailureKeepsTheRecord() throws Exception {
		var connections = new AtomicInteger(-1);
		doAnswer(call -> {
			connections.set(dataSource.getHikariPoolMXBean().getActiveConnections());
			return null;
		}).when(mailSender).send(any(MimeMessage.class));
		UUID position = member("STAFF").positionId();
		invite(admin, position).andExpect(status().isCreated());
		assertEquals(0, connections.get());

		doThrow(new MailSendException("panne")).when(mailSender).send(any(MimeMessage.class));
		String email = "panne-" + UUID.randomUUID() + "@example.org";
		invite(admin, position, email).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("INVITATION_NOT_SENT"));
		var saved = employees.findByEmail(email).orElseThrow();
		assertEquals(0, invitations(saved.id()));

		org.mockito.Mockito.reset(mailSender);
		createRealMessages();
		String resend = school.url() + "/employees/" + saved.id() + "/invitation";
		send(post(resend), admin, null).andExpect(status().isOk());
		String token = lastToken();
		doThrow(new MailSendException("panne")).when(mailSender).send(any(MimeMessage.class));
		send(post(resend), admin, null).andExpect(status().isServiceUnavailable());
		assertEquals(1, invitations(saved.id()));
		mvc.perform(post("/api/v1/employees/invitations/accept").contentType(MediaType.APPLICATION_JSON)
			.content("{\"token\":\"" + token + "\",\"password\":\"mot-de-passe-solide\"}")).andExpect(status().isNoContent());
	}

	private int invitations(UUID employee) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM employee_invitations WHERE employee_id = ?", Integer.class, employee);
	}

	private String lastToken() {
		var captor = ArgumentCaptor.forClass(MimeMessage.class);
		verify(mailSender, atLeastOnce()).send(captor.capture());
		return MailMessages.text(captor.getValue()).split("token=")[1].split("\\s")[0];
	}

	private Member member(ResultActions createdRole) throws Exception {
		return member(roleCode(createdRole));
	}

	private Member member(String role) {
		String email = "membre-" + UUID.randomUUID() + "@example.org";
		UUID account = accounts.createEmployeeAccount(email, "test-password-21", Set.of(role));
		UUID position = positions.save(school.id(), "Poste " + UUID.randomUUID(), Set.of(role)).id();
		UUID id = employees.save("D-" + UUID.randomUUID().toString().substring(0, 8), "Emma", "Ployee", email, position, Set.of()).id();
		employees.attachUserAccount(id, account);
		return new Member(id, email, position);
	}

	private ResultActions role(Member author, String... permissions) throws Exception {
		return send(post(school.url() + "/roles"), author, "{\"code\":\"R" + UUID.randomUUID().toString().replace("-", "").toUpperCase()
			+ "\",\"name\":\"Rôle\",\"permissionCodes\":[\"" + String.join("\",\"", permissions) + "\"]}");
	}

	private static String roleCode(ResultActions created) throws Exception {
		return JsonPath.read(created.andReturn().getResponse().getContentAsString(), "$.code");
	}

	private ResultActions invite(Member author, UUID position) throws Exception {
		return invite(author, position, "invite-" + UUID.randomUUID() + "@example.org");
	}

	private ResultActions invite(Member author, UUID position, String email) throws Exception {
		return send(post(school.url() + "/employees"), author, "{\"firstName\":\"A\",\"lastName\":\"B\",\"email\":\"" + email
			+ "\",\"positionId\":\"" + position + "\"}");
	}

	private String url(Member member) {
		return school.url() + "/employees/" + member.id();
	}

	private static void refused(ResultActions actions) throws Exception {
		actions.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("PERMISSION_NOT_HELD"));
	}

	private ResultActions send(MockHttpServletRequestBuilder request, Member member, String json) throws Exception {
		request.header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.issue(
			UsernamePasswordAuthenticationToken.authenticated(member.email(), null, List.of())).value());
		if (json != null) {
			request.contentType(MediaType.APPLICATION_JSON).content(json);
		}
		return mvc.perform(request);
	}
}
