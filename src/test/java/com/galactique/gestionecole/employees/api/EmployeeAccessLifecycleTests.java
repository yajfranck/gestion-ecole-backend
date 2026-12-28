package com.galactique.gestionecole.employees.api;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.galactique.gestionecole.employees.domain.Employee;
import com.galactique.gestionecole.employees.domain.EmployeeRepository;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.positions.domain.PositionRepository;
import com.galactique.gestionecole.security.domain.Role;
import com.galactique.gestionecole.security.domain.SecurityAccountProvisioner;
import com.galactique.gestionecole.security.domain.UserAccountRepository;
import com.galactique.gestionecole.support.LicensedEstablishmentFixture;
import com.jayway.jsonpath.JsonPath;
import com.galactique.gestionecole.support.MailMessages;
import jakarta.mail.internet.MimeMessage;

/** Accès d'une personne qui travaille dans plusieurs écoles, est aussi tuteur, ou revient après un départ. */
@SpringBootTest(properties = {"management.health.mail.enabled=false",
	"spring.datasource.url=jdbc:h2:mem:employee_lifecycle;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
@ActiveProfiles("local")
class EmployeeAccessLifecycleTests {
	private static final String PASSWORD = "lifecycle-password-21";

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired EstablishmentRepository schools;
	@Autowired LicenseApplicationService licenses;
	@Autowired PositionRepository positions;
	@Autowired EmployeeRepository employees;
	@Autowired SecurityAccountProvisioner accounts;
	@Autowired UserAccountRepository userAccounts;
	@MockitoBean JavaMailSender mailSender;

	@org.junit.jupiter.api.BeforeEach
	void createRealMessages() { MailMessages.createRealMessages(mailSender); }

	@Test
	void changingRolesInOneSchoolKeepsThoseOfTheOtherAndThePlatformRole() throws Exception {
		UUID first = school();
		UUID second = school();
		String email = email();
		UUID account = accounts.createEmployeeAccount(email, PASSWORD, Set.of("STAFF"));
		jdbc.update("INSERT INTO security_user_roles(user_account_id, role_id) SELECT ?, id FROM security_roles WHERE code = 'ADMIN'", account);
		Employee staff = member(first, email, "STAFF", account);
		member(second, email, "ESTABLISHMENT_ADMIN", account);
		accounts.addEmployeeRoles(account, Set.of("ESTABLISHMENT_ADMIN"));

		send(put(url(first, staff) + "/roles"), "{\"roleCodes\":[]}", "can_employee_assign_roles").andExpect(status().isOk());
		assertEquals(Set.of("ADMIN", "STAFF", "ESTABLISHMENT_ADMIN"), roles(email));

		send(put("/api/v1/establishments/" + first + "/positions/" + staff.positionId() + "/roles"),
			"{\"roleCodes\":[\"STAFF\"]}", "can_position_assign_roles").andExpect(status().isOk());
		assertEquals(Set.of("ADMIN", "STAFF", "ESTABLISHMENT_ADMIN"), roles(email));

		UUID other = positions.save(first, "Other", Set.of("STAFF")).id();
		send(patch(url(first, staff)), "{\"firstName\":\"Renamed\",\"positionId\":\"" + other + "\"}", "can_employee_update")
			.andExpect(status().isOk());
		assertEquals(Set.of("ADMIN", "STAFF", "ESTABLISHMENT_ADMIN"), roles(email));

		send(patch(url(first, staff)), "{\"email\":\"" + email() + "\"}", "can_employee_update").andExpect(status().isConflict());

		send(delete(url(first, staff)), null, "can_employee_delete").andExpect(status().isNoContent());
		assertEquals(Set.of("ADMIN", "ESTABLISHMENT_ADMIN"), roles(email));
		login(email).andExpect(status().isOk());
	}

	@Test
	void anExpiredInvitationCanBeSentAgainAndOnlyTheLastLinkWorks() throws Exception {
		UUID school = school();
		String email = email();
		Employee employee = invite(school, email);
		String oldToken = lastToken();
		jdbc.update("UPDATE employee_invitations SET expires_at = created_at WHERE employee_id = ?", employee.id());

		send(post(url(school, employee) + "/invitation"), null, "can_employee_read").andExpect(status().isForbidden());
		send(post(url(school(), employee) + "/invitation"), null, "can_employee_create").andExpect(status().isNotFound());
		send(post(url(school, employee) + "/invitation"), null, "can_employee_create").andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("INVITATION_SENT"));
		String newToken = lastToken();
		accept(oldToken).andExpect(status().is4xxClientError());
		accept(newToken).andExpect(status().isNoContent());
		login(email).andExpect(status().isOk());
		send(post(url(school, employee) + "/invitation"), null, "can_employee_create").andExpect(status().isConflict());
	}

	@Test
	void correctingAPendingEmailInvalidatesTheLinkSentToTheWrongAddress() throws Exception {
		UUID school = school();
		Employee employee = invite(school, email());
		String wrongLink = lastToken();
		String corrected = email();
		send(patch(url(school, employee)), "{\"email\":\"" + corrected + "\"}", "can_employee_update").andExpect(status().isOk());
		accept(wrongLink).andExpect(status().is4xxClientError());
		accept(lastToken()).andExpect(status().isNoContent());
		login(corrected).andExpect(status().isOk());
	}

	@Test
	void aDepartedEmployeeKeepsTheGuardianPortalAndCanComeBack() throws Exception {
		UUID school = school();
		String email = email();
		UUID account = accounts.createEmployeeAccount(email, PASSWORD, Set.of("STAFF"));
		Employee employee = member(school, email, "STAFF", account);
		accounts.addGuardianRole(account);

		send(delete(url(school, employee)), null, "can_employee_delete").andExpect(status().isNoContent());
		assertEquals(Set.of("PARENT"), roles(email));
		login(email).andExpect(status().isOk());

		send(post(url(school, employee) + "/reactivation"), null, "can_employee_update").andExpect(status().isForbidden());
		send(post(url(school, employee) + "/reactivation"), null, "can_employee_delete").andExpect(status().isOk());
		assertEquals(Set.of("PARENT", "STAFF"), roles(email));
		send(post(url(school, employee) + "/reactivation"), null, "can_employee_delete").andExpect(status().isConflict());
	}

	@Test
	void anAccountClosedByADepartureReopensWithoutItsFormerRoles() throws Exception {
		UUID school = school();
		String email = email();
		UUID account = accounts.createEmployeeAccount(email, PASSWORD, Set.of("ESTABLISHMENT_ADMIN"));
		Employee employee = member(school, email, "ESTABLISHMENT_ADMIN", account);
		String refresh = JsonPath.read(login(email).andReturn().getResponse().getContentAsString(), "$.refreshToken");
		send(delete(url(school, employee)), null, "can_employee_delete").andExpect(status().isNoContent());
		assertFalse(userAccounts.findByUsername(email).orElseThrow().enabled());
		login(email).andExpect(status().isUnauthorized());
		refresh(refresh).andExpect(status().isUnauthorized());

		UUID other = school();
		invite(other, email);
		assertTrue(userAccounts.findByUsername(email).orElseThrow().enabled());
		assertEquals(Set.of("STAFF"), roles(email));

		UUID guardianSchool = school();
		String formerEmail = email();
		UUID former = accounts.createEmployeeAccount(formerEmail, PASSWORD, Set.of("STAFF"));
		send(delete(url(guardianSchool, member(guardianSchool, formerEmail, "STAFF", former))), null, "can_employee_delete")
			.andExpect(status().isNoContent());
		accounts.addGuardianRole(former);
		assertEquals(Set.of("PARENT"), roles(formerEmail));
		login(formerEmail).andExpect(status().isOk());
	}

	@Test
	void reopeningASchoolRestoresOnlyTheEmployeesItsClosureHadDisabled() throws Exception {
		UUID school = school();
		UUID otherSchool = school();
		String email = email();
		UUID account = accounts.createEmployeeAccount(email, PASSWORD, Set.of("STAFF"));
		Employee employee = member(school, email, "STAFF", account);
		String sharedEmail = email();
		UUID sharedAccount = accounts.createEmployeeAccount(sharedEmail, PASSWORD, Set.of("STAFF", "ESTABLISHMENT_ADMIN"));
		member(school, sharedEmail, "ESTABLISHMENT_ADMIN", sharedAccount);
		member(otherSchool, sharedEmail, "STAFF", sharedAccount);
		String formerEmail = email();
		Employee former = member(school, formerEmail, "STAFF", accounts.createEmployeeAccount(formerEmail, PASSWORD, Set.of("STAFF")));
		send(delete(url(school, former)), null, "can_employee_delete").andExpect(status().isNoContent());
		Employee withoutAccount = invite(school, email());
		Employee withoutPosition = member(school, email(), "STAFF", null);
		Employee departedWhileClosed = member(school, email(), "STAFF", null);
		clearInvocations(mailSender);

		send(delete("/api/v1/establishments/" + school), null, "can_establishment_delete").andExpect(status().isNoContent());
		login(email).andExpect(status().isUnauthorized());
		assertEquals(Set.of("STAFF"), roles(sharedEmail));
		send(post(url(school, employee) + "/reactivation"), null, "can_employee_delete").andExpect(status().is4xxClientError());
		send(delete(url(school, departedWhileClosed)), null, "can_employee_delete").andExpect(status().is2xxSuccessful());
		positions.disable(withoutPosition.positionId(), school);

		send(post("/api/v1/establishments/" + school + "/reactivation"), null, "can_establishment_update").andExpect(status().isForbidden());
		send(post("/api/v1/establishments/" + school + "/reactivation"), null, "can_establishment_delete").andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value(school.toString())).andExpect(jsonPath("$.enabled").value(true))
			.andExpect(jsonPath("$.reactivatedEmployees").value(3)).andExpect(jsonPath("$.skippedEmployees").value(1));
		login(email).andExpect(status().isOk());
		assertEquals(Set.of("STAFF", "ESTABLISHMENT_ADMIN"), roles(sharedEmail));
		login(formerEmail).andExpect(status().isUnauthorized());
		assertTrue(employees.findById(withoutAccount.id()).orElseThrow().enabled());
		assertFalse(employees.findById(former.id()).orElseThrow().enabled());
		assertFalse(employees.findById(withoutPosition.id()).orElseThrow().enabled());
		assertFalse(employees.findById(departedWhileClosed.id()).orElseThrow().enabled());
		verifyNoInteractions(mailSender);
		assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM employees WHERE establishment_id = ? AND disabled_by_closure = TRUE",
			Integer.class, school));

		send(post("/api/v1/establishments/" + school + "/reactivation"), null, "can_establishment_delete").andExpect(status().isOk())
			.andExpect(jsonPath("$.reactivatedEmployees").value(0)).andExpect(jsonPath("$.skippedEmployees").value(0));
	}

	@Test
	void aSchoolClosedBeforeTheMarkerExistedKeepsItsEmployeesInactive() throws Exception {
		UUID school = school();
		String email = email();
		Employee employee = member(school, email, "STAFF", accounts.createEmployeeAccount(email, PASSWORD, Set.of("STAFF")));
		send(delete("/api/v1/establishments/" + school), null, "can_establishment_delete").andExpect(status().isNoContent());
		jdbc.update("UPDATE employees SET disabled_by_closure = FALSE WHERE id = ?", employee.id());

		send(post("/api/v1/establishments/" + school + "/reactivation"), null, "can_establishment_delete").andExpect(status().isOk())
			.andExpect(jsonPath("$.reactivatedEmployees").value(0)).andExpect(jsonPath("$.skippedEmployees").value(0));
		login(email).andExpect(status().isUnauthorized());
		send(post(url(school, employee) + "/reactivation"), null, "can_employee_delete").andExpect(status().isOk());
		login(email).andExpect(status().isOk());
	}

	@Test
	void loginAndRefreshDescribeRightsPerSchoolAndLogoutEndsTheSession() throws Exception {
		UUID first = school();
		UUID second = school();
		String email = email();
		UUID account = accounts.createEmployeeAccount(email, PASSWORD, Set.of("STAFF", "ESTABLISHMENT_ADMIN"));
		member(first, email, "STAFF", account);
		member(second, email, "ESTABLISHMENT_ADMIN", account);

		String response = login(email).andExpect(status().isOk())
			.andExpect(jsonPath("$.authorization.platformScope").value(false))
			.andExpect(jsonPath("$.authorization.platformPermissions").isEmpty())
			.andExpect(jsonPath("$.authorization.establishmentPermissions", hasKey(first.toString())))
			.andExpect(jsonPath("$.authorization.establishmentPermissions['" + second + "']", hasItem("can_employee_create")))
			.andExpect(jsonPath("$.authorization.establishmentPermissions['" + first + "']", not(hasItem("can_employee_create"))))
			.andReturn().getResponse().getContentAsString();
		String rotated = refresh(JsonPath.read(response, "$.refreshToken")).andExpect(status().isOk())
			.andExpect(jsonPath("$.authorization.establishmentPermissions", hasKey(second.toString())))
			.andReturn().getResponse().getContentAsString();
		String refreshToken = JsonPath.read(rotated, "$.refreshToken");
		mvc.perform(post("/api/v1/logout").contentType(MediaType.APPLICATION_JSON)
			.content("{\"refreshToken\":\"" + refreshToken + "\"}")).andExpect(status().isNoContent());
		refresh(refreshToken).andExpect(status().isUnauthorized());
		mvc.perform(post("/api/v1/logout").contentType(MediaType.APPLICATION_JSON)
			.content("{\"refreshToken\":\"unknown\"}")).andExpect(status().isNoContent());

		String access = JsonPath.read(rotated, "$.accessToken");
		mvc.perform(get("/api/v1/establishments/" + first + "/employees").header("Authorization", "Bearer " + access))
			.andExpect(status().isForbidden());
		mvc.perform(get("/api/v1/establishments/" + second + "/employees").header("Authorization", "Bearer " + access))
			.andExpect(status().isOk());
	}

	@Test
	void theAdministratorSeesPlatformRightsAndAMalformedIdentifierIsABadRequest() throws Exception {
		String response = mvc.perform(post("/api/v1/login").contentType(MediaType.APPLICATION_JSON)
			.content("{\"login\":\"admin-tech\",\"password\":\"admin-tech26\"}")).andExpect(status().isOk())
			.andExpect(jsonPath("$.authorization.platformScope").value(true))
			.andExpect(jsonPath("$.authorization.platformPermissions", hasItem("can_establishment_onboard")))
			.andReturn().getResponse().getContentAsString();
		String access = JsonPath.read(response, "$.accessToken");
		mvc.perform(get("/api/v1/establishments/not-a-uuid/employees").header("Authorization", "Bearer " + access))
			.andExpect(status().isBadRequest());
	}

	@Test
	void anEncodedPathGrantsOnlyTheRightsOfTheRequestedSchool() throws Exception {
		UUID staffSchool = school();
		UUID adminSchool = school();
		String email = email();
		UUID account = accounts.createEmployeeAccount(email, PASSWORD, Set.of("STAFF", "ESTABLISHMENT_ADMIN"));
		member(staffSchool, email, "STAFF", account);
		member(adminSchool, email, "ESTABLISHMENT_ADMIN", account);
		String bearer = "Bearer " + JsonPath.read(login(email).andReturn().getResponse().getContentAsString(), "$.accessToken");

		for (String segment : new String[] {"establishments", "%65stablishments", "establishment%73"}) {
			// URI.create conserve l'encodage tel quel, comme un client HTTP.
			assertEquals(403, employeesStatus(segment, staffSchool.toString(), bearer), segment);
		}
		assertEquals(200, employeesStatus("%65stablishments", adminSchool.toString(), bearer));
		String encodedDash = "%2D";
		assertEquals(403, employeesStatus("establishments", staffSchool.toString().replace("-", encodedDash), bearer));
		assertEquals(200, employeesStatus("establishments", adminSchool.toString().replace("-", encodedDash), bearer));
	}

	@Test
	void aSchoolCannotChangeTheLoginOfAGuardianOrPlatformAccount() throws Exception {
		UUID school = school();
		String guardianEmail = email();
		UUID guardian = accounts.createGuardianAccount(guardianEmail, PASSWORD);
		String platformEmail = email();
		UUID platform = accounts.createEmployeeAccount(platformEmail, PASSWORD, Set.of("STAFF"));
		jdbc.update("INSERT INTO security_user_roles(user_account_id, role_id) SELECT ?, id FROM security_roles WHERE code = 'ADMIN'", platform);

		for (String email : new String[] {guardianEmail, platformEmail}) {
			Employee employee = invite(school, email);
			assertEquals(email.equals(guardianEmail) ? guardian : platform, employee.userAccountId());
			String replacement = email();
			send(patch(url(school, employee)), "{\"email\":\"" + replacement + "\"}", "can_employee_update")
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("Email is used by a guardian or platform account"));
			assertEquals(email, employees.findById(employee.id()).orElseThrow().email());
			login(email).andExpect(status().isOk());
			login(replacement).andExpect(status().isUnauthorized());
			send(patch(url(school, employee)), "{\"firstName\":\"Renamed\",\"email\":\"" + email + "\"}", "can_employee_update")
				.andExpect(status().isOk());
		}
	}

	@Test
	void aSchoolCanStillCorrectTheLoginOfItsOwnEmployee() throws Exception {
		UUID school = school();
		String email = email();
		Employee employee = member(school, email, "STAFF", accounts.createEmployeeAccount(email, PASSWORD, Set.of("STAFF")));
		String corrected = email();
		send(patch(url(school, employee)), "{\"email\":\"" + corrected + "\"}", "can_employee_update").andExpect(status().isOk());
		login(corrected).andExpect(status().isOk());
		login(email).andExpect(status().isUnauthorized());
	}

	private int employeesStatus(String segment, String school, String bearer) throws Exception {
		return mvc.perform(get(URI.create("/api/v1/" + segment + "/" + school + "/employees")).header("Authorization", bearer))
			.andReturn().getResponse().getStatus();
	}

	private UUID school() {
		return LicensedEstablishmentFixture.create(schools, licenses, "LIFE-" + UUID.randomUUID().toString().substring(0, 8), "Lifecycle School").id();
	}

	private static String email() {
		return "lifecycle-" + UUID.randomUUID() + "@example.org";
	}

	private Employee member(UUID school, String email, String role, UUID account) {
		var position = positions.save(school, "Position " + UUID.randomUUID(), Set.of(role));
		var employee = employees.save(UUID.randomUUID().toString(), "Life", "Cycle", email, position.id(), Set.of());
		return account == null ? employee : employees.attachUserAccount(employee.id(), account);
	}

	private Employee invite(UUID school, String email) throws Exception {
		var position = positions.save(school, "Position " + UUID.randomUUID(), Set.of("STAFF"));
		send(post("/api/v1/establishments/" + school + "/employees"),
			"{\"employeeNumber\":\"E1\",\"firstName\":\"Life\",\"lastName\":\"Cycle\",\"email\":\"" + email
				+ "\",\"positionId\":\"" + position.id() + "\"}", "can_employee_create").andExpect(status().isCreated());
		return employees.findByEmailAndEstablishmentId(email, school).orElseThrow();
	}

	private static String url(UUID school, Employee employee) {
		return "/api/v1/establishments/" + school + "/employees/" + employee.id();
	}

	private Set<String> roles(String email) {
		return userAccounts.findByUsername(email).orElseThrow().roles().stream().map(Role::code).collect(Collectors.toSet());
	}

	private String lastToken() {
		var messages = ArgumentCaptor.forClass(MimeMessage.class);
		verify(mailSender, atLeastOnce()).send(messages.capture());
		String text = MailMessages.text(messages.getValue());
		return text.substring(text.indexOf("#token=") + 7).split("\\s")[0];
	}

	private ResultActions accept(String token) throws Exception {
		return mvc.perform(post("/api/v1/employees/invitations/accept").contentType(MediaType.APPLICATION_JSON)
			.content("{\"token\":\"" + token + "\",\"password\":\"" + PASSWORD + "\"}"));
	}

	private ResultActions login(String email) throws Exception {
		return mvc.perform(post("/api/v1/login").contentType(MediaType.APPLICATION_JSON)
			.content("{\"login\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"));
	}

	private ResultActions refresh(String token) throws Exception {
		return mvc.perform(post("/api/v1/refresh").contentType(MediaType.APPLICATION_JSON)
			.content("{\"refreshToken\":\"" + token + "\"}"));
	}

	private ResultActions send(MockHttpServletRequestBuilder request, String body, String permission) throws Exception {
		request.with(user("admin-tech").authorities(new SimpleGrantedAuthority(permission)));
		return mvc.perform(body == null ? request : request.contentType(MediaType.APPLICATION_JSON).content(body));
	}
}
