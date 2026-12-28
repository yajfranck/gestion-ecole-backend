package com.galactique.gestionecole.technicaladmins.api;

import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.galactique.gestionecole.security.domain.PermissionCatalog;
import com.galactique.gestionecole.security.domain.Role;
import com.galactique.gestionecole.security.domain.SecurityAccountProvisioner;
import com.galactique.gestionecole.security.domain.UserAccountRepository;
import com.galactique.gestionecole.support.MailMessages;
import com.jayway.jsonpath.JsonPath;

import jakarta.mail.internet.MimeMessage;

/** Les appels passent par de vraies connexions : les droits testés sont ceux des rôles en base. */
@SpringBootTest(properties = {"management.health.mail.enabled=false",
	"spring.datasource.url=jdbc:h2:mem:technical_admins;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
@ActiveProfiles("local")
class TechnicalAdminTests {
	private static final String URL = "/api/v1/admin/technical-admins";
	private static final String PASSWORD = "technical-password-21";

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired SecurityAccountProvisioner provisioner;
	@Autowired UserAccountRepository accounts;
	@MockitoBean JavaMailSender mailSender;
	private String superAdmin;

	@BeforeEach
	void prepare() throws Exception {
		MailMessages.createRealMessages(mailSender);
		superAdmin = JsonPath.read(login("admin-tech", "admin-tech26").andExpect(status().isOk()).andReturn().getResponse()
			.getContentAsString(), "$.accessToken");
	}

	@Test
	void anInvitedPersonActivatesTheAccountOnceAndGetsTheSuperAdministratorRights() throws Exception {
		String email = email();
		send(post(URL), superAdmin, body("  Awa ", " Ndiaye Fall ", email.toUpperCase())).andExpect(status().isCreated())
			.andExpect(jsonPath("$.firstName").value("Awa")).andExpect(jsonPath("$.lastName").value("Ndiaye Fall"))
			.andExpect(jsonPath("$.email").value(email)).andExpect(jsonPath("$.status").value("INVITED"))
			.andExpect(jsonPath("$.activated").value(false)).andExpect(jsonPath("$.invitationTokenHash").doesNotExist());
		MimeMessage message = lastMessage();
		assertEquals(email, MailMessages.recipient(message));
		assertTrue(MailMessages.text(message).contains("/accept-admin-invitation#token="));
		login(email, PASSWORD).andExpect(status().isUnauthorized());

		String token = lastToken();
		accept(token, "court").andExpect(status().isBadRequest());
		accept(token, PASSWORD).andExpect(status().isNoContent());
		accept(token, PASSWORD).andExpect(status().isUnauthorized());

		String session = login(email, PASSWORD).andExpect(status().isOk())
			.andExpect(jsonPath("$.authorization.platformScope").value(true)).andReturn().getResponse().getContentAsString();
		List<String> granted = JsonPath.read(session, "$.authorization.platformPermissions");
		Set<String> expected = new TreeSet<>(permissions(Role.SUPER_ADMIN));
		expected.removeAll(Set.of("can_technical_admin_create", "can_technical_admin_update"));
		assertEquals(expected, new TreeSet<>(granted));
		String bearer = JsonPath.read(session, "$.accessToken");
		send(get("/api/v1/role"), bearer, null).andExpect(status().isOk());
		send(get("/api/v1/admin/establishment-modules"), bearer, null).andExpect(status().isOk());
		send(get(URL), bearer, null).andExpect(status().isOk())
			.andExpect(jsonPath("$[?(@.email == '" + email + "')].status").value("ACTIVE"));
	}

	@Test
	void aTechnicalAdministratorCannotManageTechnicalAdministratorsNorGainThatRight() throws Exception {
		String bearer = activeAdmin(email());
		send(post(URL), bearer, body("A", "B", email())).andExpect(status().isForbidden());
		String other = invite(email());
		send(post(URL + "/" + other + "/invitation"), bearer, null).andExpect(status().isForbidden());
		send(post(URL + "/" + other + "/deactivation"), bearer, null).andExpect(status().isForbidden());
		send(post(URL + "/" + other + "/reactivation"), bearer, null).andExpect(status().isForbidden());

		Set<String> own = permissions(Role.TECHNICAL_ADMIN);
		Set<String> elevated = new TreeSet<>(own);
		elevated.add("can_technical_admin_create");
		send(put("/api/v1/role/" + Role.TECHNICAL_ADMIN), bearer, role(elevated)).andExpect(status().isBadRequest());
		send(put("/api/v1/role/STAFF"), bearer, role(elevated)).andExpect(status().isBadRequest());
		send(post("/api/v1/role"), bearer, "{\"code\":\"ELEVATED\"," + role(elevated).substring(1)).andExpect(status().isBadRequest());
		// Retirer ces droits au super administrateur est refusé de la même façon.
		send(put("/api/v1/role/ADMIN"), bearer, role(own)).andExpect(status().isBadRequest());
		assertEquals(own, permissions(Role.TECHNICAL_ADMIN));
		assertTrue(permissions(Role.SUPER_ADMIN).containsAll(PermissionCatalog.SUPER_ADMIN_ONLY));
	}

	@Test
	void theRoleFollowsTheSuperAdministratorRole() throws Exception {
		Set<String> original = permissions(Role.SUPER_ADMIN);
		Set<String> changed = new TreeSet<>(original);
		assertTrue(changed.add("can_employee_read"));
		assertTrue(changed.remove("can_license_offer_create"));
		try {
			send(put("/api/v1/role/ADMIN"), superAdmin, role(changed)).andExpect(status().isOk());
			Set<String> expected = new TreeSet<>(changed);
			expected.removeAll(PermissionCatalog.SUPER_ADMIN_ONLY);
			assertEquals(expected, permissions(Role.TECHNICAL_ADMIN));
		} finally {
			send(put("/api/v1/role/ADMIN"), superAdmin, role(original)).andExpect(status().isOk());
		}
	}

	@Test
	void disablingClosesTheAccessImmediatelyAndReactivatingRestoresIt() throws Exception {
		String email = email();
		String bearer = activeAdmin(email);
		String refresh = JsonPath.read(login(email, PASSWORD).andReturn().getResponse().getContentAsString(), "$.refreshToken");
		String id = id(email);
		send(post(URL + "/" + id + "/deactivation"), superAdmin, null).andExpect(status().isNoContent());
		int refused = send(get("/api/v1/role"), bearer, null).andReturn().getResponse().getStatus();
		assertTrue(refused == 401 || refused == 403, "status " + refused);
		mvc.perform(post("/api/v1/refresh").contentType(MediaType.APPLICATION_JSON).content("{\"refreshToken\":\"" + refresh + "\"}"))
			.andExpect(status().isUnauthorized());
		login(email, PASSWORD).andExpect(status().isUnauthorized());
		send(post(URL + "/" + id + "/deactivation"), superAdmin, null).andExpect(status().isConflict());

		send(post(URL + "/" + id + "/reactivation"), superAdmin, null).andExpect(status().isNoContent());
		login(email, PASSWORD).andExpect(status().isOk()).andExpect(jsonPath("$.authorization.platformScope").value(true));
		send(post(URL + "/" + id + "/invitation"), superAdmin, null).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("ALREADY_ACTIVATED"));
	}

	@Test
	void anotherAccessNeitherSurvivesNorRevivesTheRemovedRole() throws Exception {
		String email = email();
		activeAdmin(email);
		UUID account = accounts.findByUsername(email).orElseThrow().id();
		send(post(URL + "/" + id(email) + "/deactivation"), superAdmin, null).andExpect(status().isNoContent());
		// Une école rouvre ce compte comme tuteur : le rôle plateforme ne revient pas.
		provisioner.addGuardianRole(account);
		assertEquals(Set.of("PARENT"), roles(email));
		login(email, PASSWORD).andExpect(status().isOk()).andExpect(jsonPath("$.authorization.platformScope").value(false));

		send(post(URL + "/" + id(email) + "/reactivation"), superAdmin, null).andExpect(status().isNoContent());
		assertEquals(Set.of("PARENT", Role.TECHNICAL_ADMIN), roles(email));
		send(post(URL + "/" + id(email) + "/deactivation"), superAdmin, null).andExpect(status().isNoContent());
		assertEquals(Set.of("PARENT"), roles(email));
		login(email, PASSWORD).andExpect(status().isOk());
	}

	@Test
	void onlyTheLastLinkWorksAndNotAfterExpiryOrDeactivation() throws Exception {
		String email = email();
		String id = invite(email);
		String first = lastToken();
		send(post(URL + "/" + id + "/invitation"), superAdmin, null).andExpect(status().isOk());
		String second = lastToken();
		accept(first, PASSWORD).andExpect(status().isUnauthorized());

		send(post(URL + "/" + id + "/deactivation"), superAdmin, null).andExpect(status().isNoContent());
		accept(second, PASSWORD).andExpect(status().isUnauthorized());
		send(post(URL + "/" + id + "/invitation"), superAdmin, null).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INVALID_STATE"));
		send(post(URL + "/" + id + "/reactivation"), superAdmin, null).andExpect(status().isNoContent());

		jdbc.update("UPDATE technical_administrators SET invitation_expires_at = TIMESTAMP WITH TIME ZONE '2020-01-01 00:00:00+00' WHERE id = ?",
			UUID.fromString(id));
		accept(second, PASSWORD).andExpect(status().isUnauthorized());
		assertTrue(accounts.findByUsername(email).isEmpty());
	}

	@Test
	void aFailedEmailKeepsTheRecordAndThePreviousLink() throws Exception {
		String email = email();
		doThrow(new MailSendException("down")).when(mailSender).send(any(MimeMessage.class));
		send(post(URL), superAdmin, body("A", "B", email)).andExpect(status().isServiceUnavailable())
			.andExpect(jsonPath("$.code").value("INVITATION_NOT_SENT"));
		String id = id(email);

		doNothing().when(mailSender).send(any(MimeMessage.class));
		send(post(URL + "/" + id + "/invitation"), superAdmin, null).andExpect(status().isOk());
		String delivered = lastToken();
		doThrow(new MailSendException("down")).when(mailSender).send(any(MimeMessage.class));
		send(post(URL + "/" + id + "/invitation"), superAdmin, null).andExpect(status().isServiceUnavailable());
		accept(delivered, PASSWORD).andExpect(status().isNoContent());
	}

	@Test
	void invalidOrAlreadyUsedAddressesAreRefused() throws Exception {
		String email = email();
		invite(email);
		send(post(URL), superAdmin, body("A", "B", email)).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("EMAIL_ALREADY_USED"));
		String guardian = email();
		provisioner.createGuardianAccount(guardian, PASSWORD);
		send(post(URL), superAdmin, body("A", "B", guardian)).andExpect(status().isConflict());
		assertEquals(Set.of("PARENT"), roles(guardian));

		send(post(URL), superAdmin, body("", "B", email())).andExpect(status().isBadRequest());
		send(post(URL), superAdmin, body("A", " ", email())).andExpect(status().isBadRequest());
		send(post(URL), superAdmin, body("A", "B", "not-an-email")).andExpect(status().isBadRequest());
		send(post(URL + "/" + UUID.randomUUID() + "/invitation"), superAdmin, null).andExpect(status().isNotFound());
		mvc.perform(get(URL)).andExpect(status().isUnauthorized());
	}

	@Test
	void theRoleCannotBeGivenBySchools() {
		org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
			() -> provisioner.createEmployeeAccount(email(), PASSWORD, Set.of(Role.TECHNICAL_ADMIN)));
		assertTrue(Set.of("can_technical_admin_read", "can_technical_admin_create", "can_technical_admin_update").stream()
			.allMatch(PermissionCatalog::isPlatformOnly));
		assertFalse(permissions("ESTABLISHMENT_ADMIN").contains("can_technical_admin_read"));
	}

	@Test
	void operationsAreJournaledWithoutTheAddress() throws Exception {
		String email = email();
		invite(email);
		accept(lastToken(), PASSWORD).andExpect(status().isNoContent());
		send(get("/api/v1/admin/audit-events?size=50"), superAdmin, null).andExpect(status().isOk())
			.andExpect(jsonPath("$.content[*].action", hasItem("TECHNICAL_ADMIN_CREATE")))
			.andExpect(jsonPath("$.content[*].action", hasItem("ACCEPT_INVITATION")))
			.andExpect(result -> assertFalse(result.getResponse().getContentAsString().contains(email)));
	}

	private String activeAdmin(String email) throws Exception {
		invite(email);
		accept(lastToken(), PASSWORD).andExpect(status().isNoContent());
		return JsonPath.read(login(email, PASSWORD).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(),
			"$.accessToken");
	}

	private String invite(String email) throws Exception {
		return JsonPath.read(send(post(URL), superAdmin, body("Awa", "Ndiaye", email)).andExpect(status().isCreated()).andReturn()
			.getResponse().getContentAsString(), "$.id");
	}

	private String id(String email) {
		return jdbc.queryForObject("SELECT id FROM technical_administrators WHERE email = ?", UUID.class, email).toString();
	}

	private Set<String> permissions(String role) {
		return new TreeSet<>(jdbc.queryForList("""
			SELECT p.code FROM security_permissions p JOIN security_role_permissions rp ON rp.permission_id = p.id
			JOIN security_roles r ON r.id = rp.role_id WHERE r.code = ?
			""", String.class, role));
	}

	private Set<String> roles(String email) {
		return accounts.findByUsername(email).orElseThrow().roles().stream().map(Role::code).collect(Collectors.toSet());
	}

	private MimeMessage lastMessage() {
		var messages = ArgumentCaptor.forClass(MimeMessage.class);
		verify(mailSender, atLeastOnce()).send(messages.capture());
		return messages.getValue();
	}

	private String lastToken() {
		String text = MailMessages.text(lastMessage());
		return text.substring(text.indexOf("#token=") + 7).split("\\s")[0];
	}

	private static String email() {
		return "technical-" + UUID.randomUUID() + "@example.org";
	}

	private static String body(String firstName, String lastName, String email) {
		return "{\"firstName\":\"" + firstName + "\",\"lastName\":\"" + lastName + "\",\"email\":\"" + email + "\"}";
	}

	private static String role(Set<String> permissions) {
		return "{\"name\":\"Role\",\"permissionCodes\":" + permissions.stream().map(code -> "\"" + code + "\"")
			.collect(Collectors.joining(",", "[", "]")) + "}";
	}

	private ResultActions accept(String token, String password) throws Exception {
		return mvc.perform(post(URL + "/invitations/accept").contentType(MediaType.APPLICATION_JSON)
			.content("{\"token\":\"" + token + "\",\"password\":\"" + password + "\"}"));
	}

	private ResultActions login(String email, String password) throws Exception {
		return mvc.perform(post("/api/v1/login").contentType(MediaType.APPLICATION_JSON)
			.content("{\"login\":\"" + email + "\",\"password\":\"" + password + "\"}"));
	}

	private ResultActions send(MockHttpServletRequestBuilder request, String bearer, String body) throws Exception {
		request.header("Authorization", "Bearer " + bearer);
		return mvc.perform(body == null ? request : request.contentType(MediaType.APPLICATION_JSON).content(body));
	}
}
