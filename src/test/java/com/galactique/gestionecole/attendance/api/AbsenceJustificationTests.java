package com.galactique.gestionecole.attendance.api;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.galactique.gestionecole.support.SchoolWorld;
import com.jayway.jsonpath.JsonPath;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
class AbsenceJustificationTests {
	private static final byte[] PDF = "%PDF-1.4 certificat".getBytes();

	@TempDir
	static Path storage;

	@DynamicPropertySource
	static void storage(DynamicPropertyRegistry registry) {
		registry.add("app.learning.storage-root", () -> storage.toString());
	}

	@Autowired
	private ApplicationContext context;
	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private JdbcTemplate jdbc;

	private SchoolWorld world;
	private SchoolWorld.School school;
	private UUID child;
	private UUID classmate;
	private SchoolWorld.Person parent;

	@BeforeEach
	void setUp() {
		world = new SchoolWorld(context);
		school = world.school();
		child = world.student(school);
		classmate = world.student(school);
		// L'appel se fait par salle.
		jdbc.update("UPDATE enrollments SET classroom_id = (SELECT id FROM classrooms WHERE school_class_id = ? AND academic_year_id = ?) "
			+ "WHERE academic_year_id = ?", school.classId(), school.yearId(), school.yearId());
		parent = world.guardian(child);
	}

	@Test
	void anAcceptedRequestJustifiesRecordedAndLaterAbsencesOfThatChildOnly() throws Exception {
		record(child, "2026-03-02", "ABSENT");
		record(classmate, "2026-03-02", "ABSENT");
		record(child, "2026-03-03", "LATE");
		String id = id(submit(parent, child, "2026-03-02", "2026-03-04", new MockMultipartFile("file", "certificat.pdf", "application/pdf", PDF))
			.andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING"))
			.andExpect(jsonPath("$.fileName").value("certificat.pdf")).andExpect(jsonPath("$.submittedBy").doesNotExist()));
		assertEquals(false, justified(child, "2026-03-02"));

		world.send(get(staffUrl() + "?status=PENDING"), "admin-tech", null, "can_attendance_write").andExpect(status().isOk())
			.andExpect(jsonPath("$.content", hasSize(1))).andExpect(jsonPath("$.content[0].studentId").value(child.toString()));
		assertArrayEquals(PDF, world.send(get(staffUrl() + "/" + id + "/document"), "admin-tech", null, "can_attendance_write")
			.andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
		review(id, "{\"accepted\":true}").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACCEPTED"));

		record(child, "2026-03-04", "ABSENT");
		record(child, "2026-03-05", "ABSENT");
		assertEquals(true, justified(child, "2026-03-02"));
		assertEquals(false, justified(child, "2026-03-03"));
		assertEquals(true, justified(child, "2026-03-04"));
		assertEquals(false, justified(child, "2026-03-05"));
		assertEquals(false, justified(classmate, "2026-03-02"));
		review(id, "{\"accepted\":false,\"comment\":\"Trop tard\"}").andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("ALREADY_REVIEWED"));
		world.send(delete(parentUrl(child) + "/" + id), parent.email(), null, "can_guardian_absence_write").andExpect(status().isConflict());
	}

	@Test
	void aRefusalNeedsACommentAndLetsTheParentSendAnotherRequest() throws Exception {
		record(child, "2026-03-02", "ABSENT");
		String id = id(submit(parent, child, "2026-03-02", "2026-03-02", null).andExpect(status().isCreated()));
		submit(parent, child, "2026-03-01", "2026-03-10", null).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("OVERLAPPING_REQUEST"));
		review(id, "{\"accepted\":false}").andExpect(status().isBadRequest());
		review(id, "{\"accepted\":false,\"comment\":\"Pièce illisible\"}").andExpect(status().isOk());
		assertEquals(false, justified(child, "2026-03-02"));
		submit(parent, child, "2026-03-02", "2026-03-02", null).andExpect(status().isCreated());
		world.send(get(parentUrl(child)), parent.email(), null, "can_guardian_read_children").andExpect(status().isOk())
			.andExpect(jsonPath("$", hasSize(2))).andExpect(jsonPath("$[1].reviewComment").value("Pièce illisible"));
	}

	@Test
	void withdrawingRemovesTheRequestAndItsFile() throws Exception {
		long before = files();
		String id = id(submit(parent, child, "2026-03-02", "2026-03-02", new MockMultipartFile("file", "mot.pdf", "application/pdf", PDF))
			.andExpect(status().isCreated()));
		assertEquals(before + 1, files());
		world.send(delete(parentUrl(child) + "/" + id), parent.email(), null, "can_guardian_absence_write").andExpect(status().isNoContent());
		assertEquals(before, files());
		world.send(get(parentUrl(child)), parent.email(), null, "can_guardian_read_children").andExpect(jsonPath("$", hasSize(0)));
	}

	@Test
	void refusesOtherFamiliesOtherSchoolsAndInvalidInput() throws Exception {
		String id = id(submit(parent, child, "2026-03-02", "2026-03-02", new MockMultipartFile("file", "mot.pdf", "application/pdf", PDF))
			.andExpect(status().isCreated()));
		var stranger = world.guardian(classmate);
		submit(stranger, child, "2026-04-02", "2026-04-02", null).andExpect(status().isNotFound());
		world.send(get(parentUrl(classmate) + "/" + id + "/document"), stranger.email(), null, "can_guardian_read_children")
			.andExpect(status().isNotFound());
		world.send(delete(parentUrl(classmate) + "/" + id), stranger.email(), null, "can_guardian_absence_write").andExpect(status().isNotFound());
		var other = world.school();
		world.send(post(other.yearUrl() + "/absence-justifications/" + id + "/review"), "admin-tech", "{\"accepted\":true}", "can_attendance_write")
			.andExpect(status().isNotFound());
		var outsider = world.employee(other);
		world.send(get(staffUrl()), outsider.email(), null, "can_attendance_write").andExpect(result ->
			assertEquals(true, java.util.Set.of(403, 404).contains(result.getResponse().getStatus())));
		world.send(get(staffUrl()), "admin-tech", null, "can_attendance_read").andExpect(status().isForbidden());

		submit(parent, child, "2026-05-05", "2026-05-04", null).andExpect(status().isBadRequest());
		submit(parent, child, "2019-05-05", "2019-05-05", null).andExpect(status().isBadRequest());
		submit(parent, child, "2026-05-05", "2026-05-05", new MockMultipartFile("file", "virus.pdf", "application/pdf", "MZ".getBytes()))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_DOCUMENT"));
		mockMvc.perform(get(parentUrl(child))).andExpect(status().isUnauthorized());
	}

	private ResultActions submit(SchoolWorld.Person guardian, UUID student, String from, String to, MockMultipartFile file) throws Exception {
		var request = multipart(parentUrl(student));
		if (file != null) { request.file(file); }
		return mockMvc.perform(request.param("startsOn", from).param("endsOn", to).param("reason", "Maladie")
			.with(user(guardian.email()).authorities(new SimpleGrantedAuthority("can_guardian_absence_write"))));
	}

	private ResultActions review(String id, String body) throws Exception {
		return world.send(post(staffUrl() + "/" + id + "/review"), "admin-tech", body, "can_attendance_write");
	}

	private void record(UUID student, String date, String status) throws Exception {
		String room = jdbc.queryForObject("SELECT CAST(classroom_id AS VARCHAR) FROM enrollments WHERE student_id = ?", String.class, student);
		world.send(put(school.yearUrl() + "/classes/" + school.classId() + "/attendance/" + date), "admin-tech",
			"{\"classroomId\":\"" + room + "\",\"entries\":[{\"studentId\":\"" + student + "\",\"status\":\"" + status
				+ "\",\"absenceJustified\":false}]}", "can_attendance_write").andExpect(status().isOk());
	}

	private Boolean justified(UUID student, String date) {
		return jdbc.queryForObject("SELECT a.absence_justified FROM attendance_records a JOIN enrollments e ON e.id = a.enrollment_id "
			+ "WHERE e.student_id = ? AND a.attendance_date = ?", Boolean.class, student, java.time.LocalDate.parse(date));
	}

	private String staffUrl() { return school.yearUrl() + "/absence-justifications"; }

	private String parentUrl(UUID student) {
		return school.url() + "/guardians/me/children/" + student + "/school-years/" + school.yearId() + "/absence-justifications";
	}

	private static String id(ResultActions result) throws Exception {
		return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
	}

	private static long files() throws IOException {
		Path folder = storage.resolve("absences");
		if (!Files.isDirectory(folder)) { return 0; }
		try (var files = Files.list(folder)) { return files.count(); }
	}
}
