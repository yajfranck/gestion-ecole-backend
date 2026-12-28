package com.galactique.gestionecole.modules.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.galactique.gestionecole.enrollments.application.EnrollmentApplicationService;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.licenses.domain.LicenseFeature;
import com.galactique.gestionecole.modules.domain.SchoolModule;
import com.galactique.gestionecole.security.application.AuthorizationResolver;
import com.galactique.gestionecole.security.domain.PermissionCatalog;
import com.galactique.gestionecole.security.infrastructure.jwt.JwtTokenService;
import com.galactique.gestionecole.students.domain.StudentRepository;
import com.galactique.gestionecole.support.SchoolWorld;
import com.galactique.gestionecole.support.SchoolWorld.School;
import com.galactique.gestionecole.tuition.application.CreateTuitionFeeCommand;
import com.galactique.gestionecole.tuition.application.TuitionApplicationService;
import com.galactique.gestionecole.tuition.application.TuitionFeeTypeProvisioningService;
import com.galactique.gestionecole.support.MailMessages;

/** Modules coupés par la plateforme, vérifiés avec de vrais jetons : les droits viennent de la base. */
@SpringBootTest(properties = {"management.health.mail.enabled=false",
	"spring.datasource.url=jdbc:h2:mem:module_tests;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
@ActiveProfiles("local")
class SchoolModuleTests {
	private static final String URL = "/api/v1/admin/establishment-modules";
	private static final String ADMIN = "admin-tech";

	@Autowired ApplicationContext context;
	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired JwtTokenService tokens;
	@Autowired AuthorizationResolver authorizations;
	@Autowired LicenseApplicationService licenses;
	@Autowired TuitionApplicationService tuition;
	@Autowired TuitionFeeTypeProvisioningService feeTypes;
	@Autowired EnrollmentApplicationService enrollments;
	@Autowired StudentRepository students;
	@MockitoBean JavaMailSender mailSender;

	@org.junit.jupiter.api.BeforeEach
	void createRealMessages() { MailMessages.createRealMessages(mailSender); }
	SchoolWorld world;

	@BeforeEach
	void setUp() {
		world = new SchoolWorld(context);
	}

	@Test
	void everyModuleIsEnabledByDefaultAndTheListTellsWhatTheOfferIncludes() throws Exception {
		School school = world.school();
		String code = jdbc.queryForObject("SELECT code FROM establishments WHERE id = ?", String.class, school.id());
		send(get(URL).param("search", code.toLowerCase()), ADMIN).andExpect(status().isOk())
			.andExpect(jsonPath("$.totalElements").value(1))
			.andExpect(jsonPath("$.content[0].establishmentId").value(school.id().toString()))
			.andExpect(jsonPath("$.content[0].modules.length()").value(SchoolModule.values().length))
			.andExpect(jsonPath("$.content[0].modules[?(@.enabled == false)]").isEmpty())
			.andExpect(jsonPath("$.content[0].modules[?(@.module == 'TUITION')].licensed").value(true))
			.andExpect(jsonPath("$.content[0].modules[?(@.module == 'MULTI_CAMPUS')].licensed").value(false));
		send(get(URL).param("size", "0"), ADMIN).andExpect(status().isBadRequest());
	}

	@Test
	void switchesModulesForSeveralSchoolsWithoutTouchingTheOthers() throws Exception {
		School first = world.school();
		School second = world.school();
		School untouched = world.school();
		update(List.of(first, second), "", "\"TIMETABLE\",\"COMMUNICATION\"").andExpect(status().isNoContent());
		for (School school : List.of(first, second)) {
			timetable(school).andExpect(status().isForbidden());
			send(get(school.url() + "/announcements"), staff(school)).andExpect(status().isForbidden());
			send(get(school.url() + "/students"), staff(school)).andExpect(status().isOk());
		}
		timetable(untouched).andExpect(status().isOk());

		update(List.of(first), "\"TIMETABLE\"", "").andExpect(status().isNoContent());
		timetable(first).andExpect(status().isOk());
		timetable(second).andExpect(status().isForbidden());
		// Un module non cité garde son réglage.
		send(get(first.url() + "/announcements"), staff(first)).andExpect(status().isForbidden());
	}

	@Test
	void theClientSnapshotListsDisabledModulesAndDropsTheirPermissions() throws Exception {
		School school = world.school();
		String email = staff(school);
		assertTrue(authorizations.snapshot(email).establishmentPermissions().get(school.id()).contains("can_attendance_read"));
		update(List.of(school), "", "\"ATTENDANCE\"").andExpect(status().isNoContent());
		var snapshot = authorizations.snapshot(email);
		assertEquals(Set.of(SchoolModule.ATTENDANCE), snapshot.disabledModules().get(school.id()));
		assertFalse(snapshot.establishmentPermissions().get(school.id()).contains("can_attendance_read"));
		assertTrue(authorizations.snapshot(ADMIN).disabledModules().get(school.id()).contains(SchoolModule.ATTENDANCE));
	}

	@Test
	void remoteSessionsAndLessonsAreSwitchedSeparately() throws Exception {
		School school = world.school();
		update(List.of(school), "", "\"LEARNING_CONTENT\"").andExpect(status().isNoContent());
		send(get(school.yearUrl() + "/remote-sessions"), staff(school)).andExpect(status().isOk());
		assertFalse(licenses.canAccessFeature(school.id(), LicenseFeature.LEARNING_CONTENT, Instant.now()));
		update(List.of(school), "\"LEARNING_CONTENT\"", "\"REMOTE_SESSIONS\"").andExpect(status().isNoContent());
		send(get(school.yearUrl() + "/remote-sessions"), staff(school)).andExpect(status().isForbidden());
		assertTrue(licenses.canAccessFeature(school.id(), LicenseFeature.LEARNING_CONTENT, Instant.now()));
	}

	@Test
	void enrollmentStillWorksWithoutFinanceAndTheFeeCanBeAppliedAfterReactivation() throws Exception {
		School school = world.school();
		feeTypes.provisionDefaults(school.id());
		UUID type = tuition.findFeeTypes(school.id(), SchoolWorld.PLATFORM).stream()
			.filter(item -> item.code().equals("SCOLARITE")).findFirst().orElseThrow().id();
		UUID fee = tuition.createFee(school.id(), school.yearId(), new CreateTuitionFeeCommand("Scolarité", new BigDecimal("100"), "XAF",
			LocalDate.of(2030, 1, 1), type, null, null, null), SchoolWorld.PLATFORM).fee().id();
		UUID student = students.save(school.id(), "Ada", "Sans frais").id();

		update(List.of(school), "", "\"TUITION\"").andExpect(status().isNoContent());
		enrollments.createImported(school.id(), school.yearId(), student, school.classId(), null, null, SchoolWorld.PLATFORM);
		assertEquals(0, charges(student));

		update(List.of(school), "\"TUITION\"", "").andExpect(status().isNoContent());
		assertEquals(1, tuition.findFees(school.id(), school.yearId(), SchoolWorld.PLATFORM).size());
		tuition.applyFee(school.id(), school.yearId(), fee, null, SchoolWorld.PLATFORM);
		assertEquals(1, charges(student));
	}

	@Test
	void parentsKeepTheirPortalButLoseTheDisabledSections() throws Exception {
		School school = world.school();
		UUID student = world.student(school);
		String parent = world.guardian(student).email();
		grantParentRole(parent);
		String child = school.url() + "/guardians/me/children/" + student + "/school-years/" + school.yearId();
		update(List.of(school), "", "\"TUITION\"").andExpect(status().isNoContent());
		send(get(child + "/summary"), parent).andExpect(status().isOk()).andExpect(jsonPath("$.balances").isEmpty());
		send(get(child + "/tuition-fees"), parent).andExpect(status().isForbidden());
		assertEquals(Set.of(SchoolModule.TUITION), authorizations.snapshot(parent).disabledModules().get(school.id()));

		update(List.of(school), "\"TUITION\"", "\"PARENT_PORTAL\"").andExpect(status().isNoContent());
		send(get(child + "/summary"), parent).andExpect(status().isForbidden());
	}

	@Test
	void onlyThePlatformMaySwitchModules() throws Exception {
		School school = world.school();
		String email = staff(school);
		send(get(URL), email).andExpect(status().isForbidden());
		send(put(URL).contentType(MediaType.APPLICATION_JSON).content(body(List.of(school.id()), "", "\"TUITION\"")), email)
			.andExpect(status().isForbidden());
		// Même avec la permission, un compte sans portée plateforme est refusé.
		world.send(put(URL), email, body(List.of(school.id()), "", "\"TUITION\""), "can_establishment_module_update")
			.andExpect(status().isForbidden());
		assertTrue(PermissionCatalog.isPlatformOnly("can_establishment_module_update"));
		send(get("/api/v1/permission"), ADMIN).andExpect(status().isOk());
	}

	@Test
	void rejectsInvalidRequestsAndChangesNothingWhenOneSchoolIsUnknown() throws Exception {
		School school = world.school();
		update(List.of(), "", "\"TUITION\"").andExpect(status().isBadRequest());
		update(List.of(school), "", "").andExpect(status().isBadRequest());
		update(List.of(school), "\"TUITION\"", "\"TUITION\"").andExpect(status().isBadRequest());
		update(List.of(school), "", "\"UNKNOWN\"").andExpect(status().isBadRequest());
		send(put(URL).contentType(MediaType.APPLICATION_JSON)
			.content(body(List.of(school.id(), UUID.randomUUID()), "", "\"TUITION\"")), ADMIN).andExpect(status().isNotFound());
		assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM establishment_modules WHERE establishment_id = ?", Integer.class, school.id()));
	}

	private ResultActions timetable(School school) throws Exception {
		return send(get(school.yearUrl() + "/timetable/non-working-days"), staff(school));
	}

	private int charges(UUID student) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM student_fee_charges WHERE student_id = ?", Integer.class, student);
	}

	/** Employé ayant le rôle d'administrateur de l'école. */
	private String staff(School school) {
		String email = world.employee(school).email();
		UUID account = jdbc.queryForObject("SELECT id FROM security_user_accounts WHERE username = ?", UUID.class, email);
		UUID role = jdbc.queryForObject("SELECT id FROM security_roles WHERE code = 'ESTABLISHMENT_ADMIN' AND establishment_id IS NULL", UUID.class);
		jdbc.update("INSERT INTO security_user_roles (user_account_id, role_id) VALUES (?, ?)", account, role);
		return email;
	}

	private void grantParentRole(String email) {
		jdbc.update("INSERT INTO security_user_roles (user_account_id, role_id) SELECT a.id, r.id FROM security_user_accounts a "
			+ "CROSS JOIN security_roles r WHERE a.username = ? AND r.code = 'PARENT' AND r.establishment_id IS NULL", email);
	}

	private ResultActions update(List<School> schools, String enabled, String disabled) throws Exception {
		return send(put(URL).contentType(MediaType.APPLICATION_JSON)
			.content(body(schools.stream().map(School::id).toList(), enabled, disabled)), ADMIN);
	}

	private static String body(List<UUID> schools, String enabled, String disabled) {
		return "{\"establishmentIds\":[" + schools.stream().map(id -> "\"" + id + "\"").collect(Collectors.joining(","))
			+ "],\"enabledModules\":[" + enabled + "],\"disabledModules\":[" + disabled + "]}";
	}

	private ResultActions send(MockHttpServletRequestBuilder request, String username) throws Exception {
		String token = tokens.issue(UsernamePasswordAuthenticationToken.authenticated(username, null, List.of())).value();
		return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
	}
}
