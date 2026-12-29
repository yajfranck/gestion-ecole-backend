package com.galactique.gestionecole.establishments.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.galactique.gestionecole.schoolclasses.domain.SchoolClass;
import com.galactique.gestionecole.schoolclasses.domain.SchoolClassRepository;
import com.galactique.gestionecole.schoolclasses.domain.Subject;
import com.galactique.gestionecole.schoolclasses.domain.SubjectRepository;
import com.galactique.gestionecole.support.MailMessages;
import jakarta.mail.internet.MimeMessage;

@SpringBootTest(properties = "management.health.mail.enabled=false")
@AutoConfigureMockMvc
@ActiveProfiles("local")
class EstablishmentOnboardingControllerTests {
	private final MockMvc mockMvc;

	@MockitoBean
	private JavaMailSender mailSender;

	@org.junit.jupiter.api.BeforeEach
	void createRealMessages() { MailMessages.createRealMessages(mailSender); }

	@Autowired private SchoolClassRepository schoolClasses;
	@Autowired private SubjectRepository subjects;
	@Autowired private com.galactique.gestionecole.tuition.domain.TuitionRepository tuition;

	@Autowired
	EstablishmentOnboardingControllerTests(MockMvc mockMvc) {
		this.mockMvc = mockMvc;
	}

	@Test
	void platformAdminCreatesEstablishmentAndInvitesItsAdministratorInOneRequest() throws Exception {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		mockMvc.perform(post("/api/v1/establishments")
			.with(platformAdmin())
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"code\":\"ONB-" + suffix + "\",\"name\":\"Onboarding School\",\"types\":[\"PRIMAIRE\",\"COLLEGE\"],"
				+ "\"administrator\":{\"employeeNumber\":\"ADMIN-" + suffix
				+ "\",\"firstName\":\"School\",\"lastName\":\"Admin\","
				+ "\"email\":\"school-admin-" + suffix + "@example.org\"}}"))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.establishment.code").value(("ONB-" + suffix).toUpperCase()))
			.andExpect(jsonPath("$.establishment.types", contains("PRIMAIRE", "COLLEGE")))
			.andExpect(jsonPath("$.administratorInvitation.status").value("INVITATION_SENT"));

		mockMvc.perform(get("/api/v1/establishments").with(establishmentReader()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[*].code", hasItem(("ONB-" + suffix).toUpperCase())));

		verify(mailSender).send(any(MimeMessage.class));
	}

	@Test
	void defaultAdminAccountCanOnboardAnEstablishmentWithItsActualPermissions() throws Exception {
		var login = mockMvc.perform(post("/api/v1/login")
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"login\":\"admin-tech\",\"password\":\"admin-tech26\"}"))
			.andExpect(status().isOk()).andReturn();
		String accessToken = com.jayway.jsonpath.JsonPath.read(
			login.getResponse().getContentAsString(), "$.accessToken");
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		mockMvc.perform(post("/api/v1/establishments")
			.header("Authorization", "Bearer " + accessToken)
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"code\":\"DEF-" + suffix + "\",\"name\":\"Default Admin School\",\"types\":[\"PRIMAIRE\"],"
				+ "\"administrator\":{\"employeeNumber\":\"DEF-ADM-" + suffix
				+ "\",\"firstName\":\"Default\",\"lastName\":\"Admin\","
				+ "\"email\":\"default-admin-" + suffix + "@example.org\"}}"))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.establishment.code").value(("DEF-" + suffix).toUpperCase(java.util.Locale.ROOT)));
	}

	@Test
	void bilingualEstablishmentExposesBothSubsystems() throws Exception {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		mockMvc.perform(post("/api/v1/establishments")
			.with(platformAdmin())
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"code\":\"BIL-" + suffix + "\",\"name\":\"Bilingual School\","
				+ "\"types\":[\"SECONDARY\",\"COLLEGE\"],"
				+ "\"administrator\":{\"employeeNumber\":\"BIL-ADM-" + suffix
				+ "\",\"firstName\":\"School\",\"lastName\":\"Admin\","
				+ "\"email\":\"bil-admin-" + suffix + "@example.org\"}}"))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.establishment.types", contains("COLLEGE", "SECONDARY")))
			.andExpect(jsonPath("$.establishment.subsystems", contains("FRANCOPHONE", "ANGLOPHONE")));
	}

	@Test
	void onboardingSeedsTheCameroonianClassesAndSubjectsOfTheDeclaredCycles() throws Exception {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		String response = mockMvc.perform(post("/api/v1/establishments")
			.with(platformAdmin())
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"code\":\"SEED-" + suffix + "\",\"name\":\"Seeded School\",\"types\":[\"COLLEGE\"],"
				+ "\"administrator\":{\"employeeNumber\":\"SEED-ADM-" + suffix
				+ "\",\"firstName\":\"School\",\"lastName\":\"Admin\","
				+ "\"email\":\"seed-admin-" + suffix + "@example.org\"}}"))
			.andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString();
		UUID establishmentId = UUID.fromString(com.jayway.jsonpath.JsonPath.read(response, "$.establishment.id"));

		// La lecture par l'API exigerait une licence, attribuée séparément : on vérifie l'amorçage en base.
		var seededClasses = schoolClasses.findAllByEstablishmentId(establishmentId);
		assertEquals(List.of("1ERE", "2NDE", "3EME", "4EME", "5EME", "6EME", "TLE"),
			seededClasses.stream().map(SchoolClass::code).sorted().toList());
		assertTrue(seededClasses.stream().anyMatch(c -> c.name().equals("Sixième")));
		assertEquals(13, subjects.findAllByEstablishmentId(establishmentId).size());
        assertEquals(java.util.Map.of("CASH", "ESPECE", "ORANGE_MONEY", "ORANGE MONEY",
            "MTN_MOBILE_MONEY", "MTN MOBILE MONEY", "BANK_TRANSFER", "VIREMENT BANCAIRE", "OTHER", "AUTRE"),
            tuition.findPaymentMethods(establishmentId).stream().collect(java.util.stream.Collectors.toMap(
                com.galactique.gestionecole.tuition.domain.TuitionPaymentMethod::code,
                com.galactique.gestionecole.tuition.domain.TuitionPaymentMethod::name)));
		assertTrue(subjects.findAllByEstablishmentId(establishmentId).stream()
			.anyMatch(subject -> subject.code().equals("FRANCAIS")));
	}

	@Test
	void onboardingRequiresAtLeastOneValidCycle() throws Exception {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		for (String types : new String[] {"", ",\"types\":[]", ",\"types\":null", ",\"types\":[\"UNIVERSITE\"]",
			",\"types\":[\"COLLEGE\",\"LYCEE\"]"}) {
			mockMvc.perform(post("/api/v1/establishments")
				.with(platformAdmin())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"code\":\"BAD-" + suffix + "\",\"name\":\"Invalid Cycles School\"" + types
					+ ",\"administrator\":{\"employeeNumber\":\"BAD-ADM-" + suffix
					+ "\",\"firstName\":\"School\",\"lastName\":\"Admin\","
					+ "\"email\":\"bad-admin-" + suffix + "@example.org\"}}"))
				.andExpect(status().isBadRequest());
		}

		// Aucun établissement ne doit subsister après ces refus.
		mockMvc.perform(get("/api/v1/establishments").with(establishmentReader()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[?(@.code == 'BAD-" + suffix.toUpperCase() + "')]").isEmpty());
	}

	@Test
	void nonPlatformAdminCannotOnboardAnEstablishment() throws Exception {
		mockMvc.perform(post("/api/v1/establishments")
			.with(user("staff@example.org").authorities(new SimpleGrantedAuthority("STAFF_ACCESS")))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"code\":\"DENIED-SCHOOL\",\"name\":\"Denied School\",\"types\":[\"PRIMAIRE\"],"
				+ "\"administrator\":{\"employeeNumber\":\"DENIED-ADMIN\","
				+ "\"firstName\":\"School\",\"lastName\":\"Admin\",\"email\":\"denied@example.org\"}}"))
			.andExpect(status().isForbidden());

		mockMvc.perform(get("/api/v1/establishments")
			.with(user("staff@example.org").authorities(new SimpleGrantedAuthority("STAFF_ACCESS"))))
			.andExpect(status().isForbidden());
	}

	private static org.springframework.test.web.servlet.request.RequestPostProcessor platformAdmin() {
		return user("admin-tech").authorities(new SimpleGrantedAuthority("ROLE_ADMIN"),
			new SimpleGrantedAuthority("can_establishment_onboard"));
	}

	private static org.springframework.test.web.servlet.request.RequestPostProcessor establishmentReader() {
		return user("admin-tech").authorities(new SimpleGrantedAuthority("ROLE_ADMIN"),
			new SimpleGrantedAuthority("can_establishment_read"));
	}
}