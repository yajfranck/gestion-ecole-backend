package com.galactique.gestionecole.notifications;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import com.galactique.gestionecole.notifications.application.NotificationDispatcher;
import com.galactique.gestionecole.security.domain.SecurityAccountProvisioner;
import com.galactique.gestionecole.shared.PhoneNumbers;
import com.galactique.gestionecole.shared.sms.SmsGateway;
import com.galactique.gestionecole.support.SchoolWorld;

@SpringBootTest(properties = "app.notifications.interval=PT10H")
@AutoConfigureMockMvc
@ActiveProfiles("local")
class PhoneAndNotificationTests {
	record Sms(String phone, String text) { }

	static class FakeSms implements SmsGateway {
		final List<Sms> sent = new CopyOnWriteArrayList<>();
		volatile boolean broken;
		@Override public boolean available() { return true; }
		@Override public void send(String phone, String text) {
			if (broken) { throw new IllegalStateException("down"); }
			sent.add(new Sms(phone, text));
		}
	}

	@TestConfiguration
	static class Gateways {
		@Bean @Primary FakeSms fakeSms() { return new FakeSms(); }
	}

	@Autowired private ApplicationContext context;
	@Autowired private MockMvc mockMvc;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private FakeSms sms;
	@Autowired private NotificationDispatcher dispatcher;

	private SchoolWorld world;
	private SchoolWorld.School school;
	private String phone;

	@BeforeEach
	void setUp() {
		world = new SchoolWorld(context);
		school = world.school(LocalDate.now().minusDays(30), LocalDate.now().plusDays(200));
		jdbc.update("DELETE FROM notification_messages");
		sms.sent.clear();
		sms.broken = false;
		phone = "6" + String.format("%08d", Math.floorMod(UUID.randomUUID().getMostSignificantBits(), 100_000_000L));
	}

	@Test
	void normalizesCameroonNumbers() {
		for (String input : List.of("699 11 22 33", "00237699112233", "+237 699-11-22-33", "237699112233")) {
			assertEquals("+237699112233", PhoneNumbers.mobile(input).orElseThrow());
		}
		for (String input : List.of("", "222112233", "+23722211223", "69911223", "abc")) {
			assertTrue(PhoneNumbers.mobile(input).isEmpty(), input);
		}
		assertEquals("+33612345678", PhoneNumbers.mobile("+33 6 12 34 56 78").orElseThrow());
	}

	@Test
	void aParentWithoutEmailSignsInWithASingleUseCode() throws Exception {
		UUID child = world.student(school);
		String guardians = school.url() + "/students/" + child + "/guardians";
		staff(post(guardians), "{\"firstName\":\"Awa\",\"lastName\":\"Ngo\"}").andExpect(status().isBadRequest());
		String linked = staff(post(guardians), "{\"firstName\":\"Awa\",\"lastName\":\"Ngo\",\"phone\":\"" + phone + "\"}").andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString();
		String guardian = jdbc.queryForObject("SELECT CAST(guardian_id AS VARCHAR) FROM guardian_student_links WHERE student_id = ?", String.class, child);
		assertTrue(linked.contains(guardian));
		publicPost("/login/phone/code", "{\"phone\":\"" + phone + "\"}").andExpect(status().isAccepted());
		Thread.sleep(200);
		assertTrue(sms.sent.isEmpty(), "aucun compte : aucun SMS");

		staff(post(guardians + "/" + guardian + "/phone-access"), null).andExpect(status().isOk()).andExpect(jsonPath("$.accountActive").value(true));
		dispatcher.dispatch();
		assertEquals("+237" + phone, sms.sent.removeFirst().phone());

		publicPost("/login/phone/code", "{\"phone\":\"+237" + phone + "\"}").andExpect(status().isAccepted());
		String code = awaitCode();
		String wrong = code.equals("000000") ? "000001" : "000000";
		login(wrong).andExpect(status().isUnauthorized());
		String access = JsonPath.read(login(code).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.accessToken");
		login(code).andExpect(status().isUnauthorized());
		mockMvc.perform(get("/api/v1/guardians/me/children").header("Authorization", "Bearer " + access)).andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(1));
		mockMvc.perform(delete("/api/v1/guardians/me/phone-access").header("Authorization", "Bearer " + access)).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("PHONE_IS_ONLY_ACCESS"));

		// Un second enfant avec le même numéro rejoint le même parent ; un parent partagé n'est plus modifiable par une école.
		var other = world.school();
		UUID second = world.student(other);
		staff(post(other.url() + "/students/" + second + "/guardians"), "{\"firstName\":\"Awa\",\"lastName\":\"Ngo\",\"phone\":\"" + phone + "\"}")
			.andExpect(status().isCreated());
		mockMvc.perform(get("/api/v1/guardians/me/children").header("Authorization", "Bearer " + access)).andExpect(jsonPath("$.length()").value(2));
		staff(post(other.url() + "/students/" + second + "/guardians/" + guardian + "/phone-access"), null).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("GUARDIAN_SHARED"));
	}

	@Test
	void fiveWrongCodesCloseTheCodeAndEmployeesCannotUseSms() throws Exception {
		UUID child = world.student(school);
		String email = "parent-" + UUID.randomUUID() + "@example.org";
		var parent = world.guardian(email, context.getBean(SecurityAccountProvisioner.class).createGuardianAccount(email, "test-password-21"), child);
		link(parent.email());
		jdbc.update("DELETE FROM phone_codes");
		publicPost("/login/phone/code", "{\"phone\":\"" + phone + "\"}").andExpect(status().isAccepted());
		String code = awaitCode();
		String wrong = code.equals("000000") ? "000001" : "000000";
		for (int i = 0; i < 5; i++) {
			login(wrong).andExpect(status().isUnauthorized());
		}
		login(code).andExpect(status().isUnauthorized());

		var employee = world.employee(school);
		parent(post("/api/v1/guardians/me/phone-access/code"), employee.email(), "{\"phone\":\"677000111\"}").andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("NOT_A_PARENT_ACCOUNT"));
	}

	@Test
	void anAbsenceIsAnnouncedOnceWithinTheSchoolSettingsAndRetriedOnFailure() throws Exception {
		UUID child = world.student(school);
		UUID room = jdbc.queryForObject("SELECT id FROM classrooms WHERE school_class_id = ? AND academic_year_id = ?", UUID.class, school.classId(), school.yearId());
		jdbc.update("UPDATE enrollments SET classroom_id = ? WHERE student_id = ?", room, child);
		var parent = world.guardian(child);
		jdbc.update("UPDATE guardian_student_links SET phone = ? WHERE student_id = ?", phone, child);
		String settings = school.url() + "/notification-settings";
		staff(get(settings), null).andExpect(jsonPath("$.smsAbsence").value(false)).andExpect(jsonPath("$.smsAvailable").value(true));
		staff(put(settings), "{\"smsAbsence\":true,\"smsPaymentReminder\":false,\"smsReportCard\":false,\"monthlySmsLimit\":1}").andExpect(status().isOk());

		String version = version(roll(child, room, "ABSENT", null));
		sms.broken = true;
		dispatcher.dispatch();
		assertTrue(sms.sent.isEmpty());
		sms.broken = false;
		dispatcher.dispatch();
		assertTrue(sms.sent.isEmpty(), "la reprise attend son délai");
		jdbc.update("UPDATE notification_messages SET next_attempt_at = created_at");
		dispatcher.dispatch();
		dispatcher.dispatch();
		assertEquals(1, sms.sent.size());
		assertEquals("+237" + phone, sms.sent.getFirst().phone());
		assertFalse(sms.sent.getFirst().text().contains("{eleve}"));

		version = version(roll(child, room, "PRESENT", version));
		version(roll(child, room, "ABSENT", version));
		dispatcher.dispatch();
		assertEquals(1, sms.sent.size(), "même absence, même jour : une seule annonce");
		staff(get(settings), null).andExpect(jsonPath("$.smsUsedThisMonth").value(1));
		world.send(get(settings), world.employee(world.school()).email(), null, "can_establishment_read").andExpect(status().isForbidden());
	}

	private void link(String username) throws Exception {
		parent(post("/api/v1/guardians/me/phone-access/code"), username, "{\"phone\":\"" + phone + "\"}").andExpect(status().isAccepted());
		String code = awaitCode();
		parent(put("/api/v1/guardians/me/phone-access"), username, "{\"phone\":\"" + phone + "\",\"code\":\"" + code + "\"}").andExpect(status().isOk())
			.andExpect(jsonPath("$.phone").value("+237" + phone));
		parent(post("/api/v1/guardians/me/phone-access/code"), username, "{\"phone\":\"" + phone + "\"}").andExpect(status().isTooManyRequests());
	}

	private String awaitCode() throws InterruptedException {
		for (int i = 0; i < 100 && sms.sent.isEmpty(); i++) {
			Thread.sleep(50);
		}
		var matcher = java.util.regex.Pattern.compile("\\d{6}").matcher(sms.sent.removeFirst().text());
		assertTrue(matcher.find());
		assertNotNull(matcher.group());
		return matcher.group();
	}

	private ResultActions roll(UUID child, UUID room, String state, String version) throws Exception {
		return world.send(put(school.yearUrl() + "/classes/" + school.classId() + "/attendance/" + LocalDate.now()), "admin-tech",
			"{\"classroomId\":\"" + room + "\",\"entries\":[{\"studentId\":\"" + child + "\",\"status\":\"" + state + "\",\"absenceJustified\":false,\"expectedUpdatedAt\":"
				+ (version == null ? null : "\"" + version + "\"") + "}]}", "can_attendance_write");
	}

	private static String version(ResultActions result) throws Exception {
		return JsonPath.<List<String>>read(result.andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$..updatedAt").getFirst();
	}

	private ResultActions login(String code) throws Exception { return publicPost("/login/phone", "{\"phone\":\"" + phone + "\",\"code\":\"" + code + "\"}"); }

	private ResultActions publicPost(String path, String body) throws Exception {
		return mockMvc.perform(post("/api/v1" + path).contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private ResultActions parent(MockHttpServletRequestBuilder request, String username, String body) throws Exception {
		return world.send(request, username, body, "can_guardian_read_children");
	}

	private ResultActions staff(MockHttpServletRequestBuilder request, String body) throws Exception {
		return world.send(request, "admin-tech", body, "can_guardian_link", "can_guardian_read", "can_establishment_read", "can_establishment_update");
	}
}
