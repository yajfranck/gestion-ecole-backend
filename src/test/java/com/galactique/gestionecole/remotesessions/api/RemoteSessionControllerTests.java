package com.galactique.gestionecole.remotesessions.api;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.ResultActions;

import com.galactique.gestionecole.schoolclasses.application.SchoolCatalogApplicationService;
import com.galactique.gestionecole.support.SchoolWorld;
import com.galactique.gestionecole.support.SchoolWorld.Person;
import com.galactique.gestionecole.support.SchoolWorld.School;
import com.jayway.jsonpath.JsonPath;

@SpringBootTest(properties = "management.health.mail.enabled=false")
@AutoConfigureMockMvc
@ActiveProfiles("local")
class RemoteSessionControllerTests {
	private static final String ADMIN = "admin-tech";
	private static final String LINK = "https://meet.example.org/salle-1";
	private static final Instant TOMORROW = Instant.now().plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.HOURS);

	@Autowired ApplicationContext context;
	@Autowired JdbcTemplate jdbc;
	private SchoolWorld world;

	@BeforeEach
	void setUp() {
		world = new SchoolWorld(context);
	}

	@Test
	void aSessionIsPlannedCorrectedAndCancelledWhileGuardiansAreTold() throws Exception {
		School school = world.school();
		Person teacher = world.employee(school);
		Person parent = world.guardian(world.student(school));
		String id = create(school, teacher, TOMORROW, 60).andExpect(status().isCreated()).andExpect(jsonPath("$.phase").value("UPCOMING"))
			.andExpect(jsonPath("$.schoolClassName").value("Sixième")).andExpect(jsonPath("$.teacherName").value("Emma Ployee"))
			.andExpect(jsonPath("$.replayUrl").value(nullValue())).andReturn().getResponse().getContentAsString();
		id = JsonPath.read(id, "$.id");
		announcements(parent, 1).andExpect(jsonPath("$.content[0].body", not(containsString("meet.example"))));

		update(school, id, "{\"title\":\"Fractions\"}").andExpect(status().isOk()).andExpect(jsonPath("$.meetingUrl").value(LINK));
		update(school, id, "{\"replayUrl\":\"https://replay.example.org/1\"}").andExpect(jsonPath("$.replayUrl").value("https://replay.example.org/1"));
		update(school, id, "{\"replayUrl\":\"\"}").andExpect(jsonPath("$.replayUrl").value(nullValue()));
		announcements(parent, 1);
		update(school, id, "{\"startsAt\":\"" + TOMORROW.plus(3, ChronoUnit.HOURS) + "\"}").andExpect(status().isOk());
		announcements(parent, 2);
		update(school, id, "{\"meetingUrl\":\"https://meet.example.org/salle-2\",\"notifyGuardians\":false}").andExpect(status().isOk());
		announcements(parent, 2);
		update(school, id, "{\"notifyGuardians\":true}").andExpect(status().isOk());
		world.send(post(url(school) + "/" + id + "/cancel"), ADMIN, null, "can_remote_session_cancel").andExpect(jsonPath("$.status").value("CANCELLED"));
		announcements(parent, 3);
		world.send(post(url(school) + "/" + id + "/cancel"), ADMIN, null, "can_remote_session_cancel").andExpect(status().isConflict());
		update(school, id, "{\"title\":\"x\"}").andExpect(status().isConflict());
		create(school, teacher, TOMORROW.plus(3, ChronoUnit.HOURS), 60).andExpect(status().isCreated());
	}

	@Test
	void overlappingSessionsOfATeacherOrAClassAreRefused() throws Exception {
		School school = world.school();
		Person teacher = world.employee(school);
		Person otherTeacher = world.employee(school);
		UUID otherClass = world.schoolClass(school, "5");
		context.getBean(SchoolCatalogApplicationService.class).assignSubject(school.id(), school.yearId(), otherClass, school.subjectId(), SchoolWorld.PLATFORM);
		create(school, teacher, TOMORROW, 60).andExpect(status().isCreated());
		create(school, otherTeacher, TOMORROW.plus(59, ChronoUnit.MINUTES), 30).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("REMOTE_SESSION_OVERLAP"));
		create(school, teacher, otherClass, TOMORROW.minus(30, ChronoUnit.MINUTES), 31, LINK).andExpect(status().isConflict());
		create(school, otherTeacher, otherClass, TOMORROW, 60, LINK).andExpect(status().isCreated());
		String next = JsonPath.read(create(school, teacher, TOMORROW.plus(60, ChronoUnit.MINUTES), 30).andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString(), "$.id");
		update(school, next, "{\"durationMinutes\":45}").andExpect(status().isOk());
		update(school, next, "{\"startsAt\":\"" + TOMORROW.plus(30, ChronoUnit.MINUTES) + "\"}").andExpect(status().isConflict());
	}

	@Test
	void onlyHttpsLinksAndConsistentReferencesAreAccepted() throws Exception {
		School school = world.school();
		School other = world.school();
		Person teacher = world.employee(school);
		for (String link : new String[] {"http://meet.example.org/a", "javascript:alert(1)", "https://", "https://user:pass@meet.example.org", "ftp://a.example.org",
			"meet.example.org", "https://meet.example.org/" + "a".repeat(2000)}) {
			create(school, teacher, school.classId(), TOMORROW, 60, link).andExpect(status().isBadRequest());
		}
		create(school, teacher, TOMORROW, 4).andExpect(status().isBadRequest());
		create(school, teacher, TOMORROW, 481).andExpect(status().isBadRequest());
		create(school, teacher, Instant.parse("2041-01-01T10:00:00Z"), 60).andExpect(status().isBadRequest());
		create(school, world.employee(other), TOMORROW, 60).andExpect(status().isBadRequest());
		create(school, teacher, world.schoolClass(school, "4"), TOMORROW, 60, LINK).andExpect(status().isBadRequest());
		create(school, teacher, other.classId(), TOMORROW, 60, LINK).andExpect(status().isNotFound());
		String id = JsonPath.read(create(school, teacher, TOMORROW, 60).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
		update(school, id, "{\"replayUrl\":\"http://replay.example.org\"}").andExpect(status().isBadRequest());
		world.send(get(other.yearUrl() + "/remote-sessions/" + id), ADMIN, null, "can_remote_session_read").andExpect(status().isNotFound());
		world.send(get(url(school)), world.employee(other).email(), null, "can_remote_session_read").andExpect(status().isForbidden());
		world.send(get(url(school)), ADMIN, null, "can_remote_session_create").andExpect(status().isForbidden());
		String day = TOMORROW.toString().substring(0, 10);
		world.send(get(url(school) + "?from=" + day + "&to=" + day), ADMIN, null, "can_remote_session_read").andExpect(jsonPath("$.content", hasSize(1)));
		world.send(get(url(school) + "?from=2039-01-01"), ADMIN, null, "can_remote_session_read").andExpect(jsonPath("$.content", hasSize(0)));
	}

	@Test
	void participationOpensWithTheSessionAndIsShownToLinkedGuardiansOnly() throws Exception {
		School school = world.school();
		Person teacher = world.employee(school);
		UUID present = world.student(school);
		UUID other = world.student(school);
		Person parent = world.guardian(present);
		String upcoming = JsonPath.read(create(school, teacher, TOMORROW, 60).andReturn().getResponse().getContentAsString(), "$.id");
		record(school, upcoming, entry(present, "PRESENT")).andExpect(status().isConflict());
		String live = JsonPath.read(create(school, teacher, Instant.now().minus(10, ChronoUnit.MINUTES), 60).andExpect(jsonPath("$.phase").value("LIVE"))
			.andReturn().getResponse().getContentAsString(), "$.id");
		record(school, live, entry(present, "PRESENT")).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(2)))
			.andExpect(jsonPath("$[?(@.studentId == '" + present + "')].status", contains("PRESENT")))
			.andExpect(jsonPath("$[?(@.studentId == '" + other + "')].status", contains(nullValue())));
		record(school, live, entry(present, "ABSENT")).andExpect(jsonPath("$[?(@.studentId == '" + present + "')].status", contains("ABSENT")));
		record(school, live, entry(present, "PRESENT") + "," + entry(present, "ABSENT")).andExpect(status().isBadRequest());
		record(school, live, entry(world.student(world.school()), "PRESENT")).andExpect(status().isBadRequest());

		String mine = school.url() + "/guardians/me/children/%s/school-years/" + school.yearId() + "/remote-sessions";
		world.send(get(mine.formatted(present)), parent.email(), null, "can_guardian_read_children").andExpect(status().isOk())
			.andExpect(jsonPath("$.content", hasSize(2))).andExpect(jsonPath("$.content[1].id").value(live))
			.andExpect(jsonPath("$.content[1].meetingUrl").value(LINK)).andExpect(jsonPath("$.content[1].participationStatus").value("ABSENT"))
			.andExpect(jsonPath("$.content[0].participationStatus").value(nullValue()));
		String day = TOMORROW.toString().substring(0, 10);
		String later = JsonPath.read(create(school, teacher, TOMORROW.plus(2, ChronoUnit.DAYS), 60).andReturn().getResponse().getContentAsString(), "$.id");
		for (var caller : java.util.Map.of(mine.formatted(present), parent.email(), url(school), ADMIN).entrySet()) {
			String permission = caller.getValue().equals(ADMIN) ? "can_remote_session_read" : "can_guardian_read_children";
			world.send(get(caller.getKey() + "?from=" + day), caller.getValue(), null, permission).andExpect(jsonPath("$.content[*].id", contains(upcoming, later)));
			world.send(get(caller.getKey() + "?to=" + day), caller.getValue(), null, permission).andExpect(jsonPath("$.content[*].id", contains(upcoming, live)));
			world.send(get(caller.getKey() + "?from=" + day + "&to=2039-01-01"), caller.getValue(), null, permission).andExpect(jsonPath("$.content[*].id", contains(later, upcoming)));
			world.send(get(caller.getKey() + "?from=" + day + "&to=2020-01-01"), caller.getValue(), null, permission).andExpect(status().isBadRequest());
		}
		world.send(get(mine.formatted(other)), parent.email(), null, "can_guardian_read_children").andExpect(status().isNotFound());
		world.send(get(url(school)), parent.email(), null, "can_remote_session_read").andExpect(status().isForbidden());
		jdbc.update("UPDATE enrollments SET status = 'CANCELLED', cancelled_at = CURRENT_TIMESTAMP, cancelled_by = 'admin-tech', cancellation_reason = 'x' WHERE student_id = ?", present);
		world.send(get(mine.formatted(present)), parent.email(), null, "can_guardian_read_children").andExpect(status().isNotFound());
	}

	private ResultActions create(School school, Person teacher, Instant startsAt, int minutes) throws Exception {
		return create(school, teacher, school.classId(), startsAt, minutes, LINK);
	}

	private ResultActions create(School school, Person teacher, UUID classId, Instant startsAt, int minutes, String link) throws Exception {
		return world.send(post(url(school)), ADMIN, "{\"schoolClassId\":\"" + classId + "\",\"subjectId\":\"" + school.subjectId() + "\",\"teacherId\":\""
			+ teacher.id() + "\",\"title\":\"Cours\",\"startsAt\":\"" + startsAt + "\",\"durationMinutes\":" + minutes + ",\"meetingUrl\":\"" + link + "\"}",
			"can_remote_session_create");
	}

	private ResultActions update(School school, String id, String json) throws Exception {
		return world.send(patch(url(school) + "/" + id), ADMIN, json, "can_remote_session_update");
	}

	private ResultActions record(School school, String id, String entries) throws Exception {
		return world.send(put(url(school) + "/" + id + "/participation"), ADMIN, "{\"entries\":[" + entries + "]}", "can_remote_session_attendance_write");
	}

	private ResultActions announcements(Person parent, int count) throws Exception {
		return world.send(get("/api/v1/me/announcements"), parent.email(), null, "can_communication_read_self").andExpect(jsonPath("$.content", hasSize(count)));
	}

	private static String entry(UUID student, String status) {
		return "{\"studentId\":\"" + student + "\",\"status\":\"" + status + "\"}";
	}

	private static String url(School school) {
		return school.yearUrl() + "/remote-sessions";
	}
}
