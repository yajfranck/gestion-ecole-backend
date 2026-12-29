package com.galactique.gestionecole.assessments.api;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.galactique.gestionecole.modules.domain.SchoolModule;
import com.galactique.gestionecole.modules.domain.SchoolModuleRepository;
import com.galactique.gestionecole.schoolclasses.domain.AcademicPeriodRepository;
import com.galactique.gestionecole.support.SchoolWorld;
import com.jayway.jsonpath.JsonPath;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
class GradeTests {
	@Autowired
	private ApplicationContext context;
	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private JdbcTemplate jdbc;

	private SchoolWorld world;
	private SchoolWorld.School school;
	private UUID room;
	private UUID awa;
	private UUID paul;
	private UUID first;
	private UUID second;
	private String url;

	@BeforeEach
	void setUp() {
		world = new SchoolWorld(context);
		school = world.school();
		awa = world.student(school);
		paul = world.student(school);
		room = jdbc.queryForObject("SELECT id FROM classrooms WHERE school_class_id = ? AND academic_year_id = ?", UUID.class, school.classId(), school.yearId());
		jdbc.update("UPDATE enrollments SET classroom_id = ? WHERE academic_year_id = ?", room, school.yearId());
		var periods = context.getBean(AcademicPeriodRepository.class);
		first = periods.save(school.yearId(), "Séquence 1", LocalDate.of(2025, 9, 1), LocalDate.of(2025, 10, 15)).id();
		second = periods.save(school.yearId(), "Séquence 2", LocalDate.of(2025, 10, 16), LocalDate.of(2025, 12, 1)).id();
		url = school.yearUrl() + "/grades";
	}

	@Test
	void publishedReportCardsAreFrozenLockedVerifiableAndReadByTheParentOnly() throws Exception {
		admin(put(url + "/classes/" + school.classId() + "/coefficients"), "{\"coefficients\":[{\"subjectId\":\"" + school.subjectId() + "\",\"coefficient\":4}]}")
			.andExpect(status().isOk()).andExpect(jsonPath("$[0].coefficient").value(4));
		String term = JsonPath.read(admin(put(url + "/settings"), settings(null, "1", "1")).andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString(), "$.terms[0].id");
		String one = assessment(first);
		scores(one, 0, "12.5", null).andExpect(status().isOk()).andExpect(jsonPath("$.assessment.version").value(1));
		scores(assessment(second), 0, "15.5", "9").andExpect(status().isOk());
		String results = url + "/classrooms/" + room + "/results/" + term;
		admin(put(results + "/council"), "{\"entries\":[{\"studentId\":\"" + awa + "\",\"appreciation\":\"Bon travail\",\"decision\":\"Tableau d'honneur\"}]}")
			.andExpect(status().isOk()).andExpect(jsonPath("$.published").value(false));

		var parent = world.guardian(awa);
		String children = school.url() + "/guardians/me/children/";
		String cards = children + awa + "/school-years/" + school.yearId() + "/report-cards";
		world.send(get(cards), parent.email(), null, "can_guardian_read_children").andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
		admin(get(results + "/students/" + awa + "/pdf"), null).andExpect(status().isNotFound());
		admin(post(results + "/publication"), null).andExpect(status().isOk()).andExpect(jsonPath("$.published").value(true));
		admin(post(results + "/publication"), null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("GRADES_PUBLISHED"));

		String id = JsonPath.read(world.send(get(cards), parent.email(), null, "can_guardian_read_children").andExpect(jsonPath("$", hasSize(1)))
			.andExpect(jsonPath("$[0].content.average").value(14.0)).andExpect(jsonPath("$[0].content.rank").value(1))
			.andExpect(jsonPath("$[0].content.rankedCount").value(2)).andExpect(jsonPath("$[0].content.mention").value("Bien"))
			.andExpect(jsonPath("$[0].content.lines[0].periods[0].average").value(12.5))
			.andExpect(jsonPath("$[0].content.lines[0].points").value(56.0)).andReturn().getResponse().getContentAsString(), "$[0].id");
		byte[] pdf = world.send(get(cards + "/" + id + "/pdf"), parent.email(), null, "can_guardian_read_children").andExpect(status().isOk())
			.andReturn().getResponse().getContentAsByteArray();
		Files.write(Path.of("target", "report-card.pdf"), pdf);
		var reader = new org.openpdf.text.pdf.PdfReader(pdf);
		String text = new org.openpdf.text.pdf.parser.PdfTextExtractor(reader).getTextFromPage(1).replaceAll("[\\s\\u00A0]+", " ");
		assertEquals(1, reader.getNumberOfPages());
		reader.close();
		for (String expected : new String[] {"Trimestre 1", "14/20", "12,5 | 15,5", "Rang : 1er sur 2", "Bon travail", "Tableau d'honneur"}) {
			assertTrue(text.contains(expected), text);
		}
		String code = jdbc.queryForObject("SELECT code FROM document_verifications WHERE subject_id = ?", String.class, UUID.fromString(id));
		mockMvc.perform(get("/api/v1/document-verifications/" + code)).andExpect(jsonPath("$.status").value("VALID"))
			.andExpect(jsonPath("$.subject").value("Trimestre 1 : 14/20, rang 1 sur 2"));

		String other = children + paul + "/school-years/" + school.yearId() + "/report-cards";
		world.send(get(other), parent.email(), null, "can_guardian_read_children").andExpect(status().is4xxClientError());
		world.send(get(children + awa + "/school-years/" + school.yearId() + "/report-cards/" + cardOf(paul) + "/pdf"), parent.email(), null,
			"can_guardian_read_children").andExpect(status().isNotFound());

		scores(one, 1, "20", null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("GRADES_PUBLISHED"));
		admin(delete(url + "/assessments/" + one), null).andExpect(status().isConflict());
		admin(put(url + "/settings"), "{\"scale\":20,\"passingAverage\":10,\"mentions\":[],\"terms\":[]}").andExpect(status().isConflict());
		admin(put(url + "/settings"), settings(term, "1", "3")).andExpect(status().isConflict());
		admin(put(url + "/classes/" + school.classId() + "/coefficients"), "{\"coefficients\":[{\"subjectId\":\"" + school.subjectId() + "\",\"coefficient\":1}]}");
		world.send(get(cards), parent.email(), null, "can_guardian_read_children").andExpect(jsonPath("$[0].content.lines[0].points").value(56.0));

		admin(delete(results + "/publication"), null).andExpect(status().isOk()).andExpect(jsonPath("$.published").value(false));
		world.send(get(cards), parent.email(), null, "can_guardian_read_children").andExpect(jsonPath("$", hasSize(0)));
		mockMvc.perform(get("/api/v1/document-verifications/" + code)).andExpect(jsonPath("$.status").value("CANCELLED"));
		scores(one, 1, "14.5", null).andExpect(status().isOk());
		admin(post(results + "/publication"), null).andExpect(status().isOk());
		mockMvc.perform(get("/api/v1/document-verifications/" + code)).andExpect(jsonPath("$.status").value("VALID"))
			.andExpect(jsonPath("$.subject").value(startsWith("Trimestre 1 : 15/20")));
	}

	@Test
	void aTeacherWritesOnlyOwnSubjectAndNeverOverwritesNewerScores() throws Exception {
		var teacher = world.employee(school);
		String body = body(first);
		world.send(post(url + "/classrooms/" + room + "/assessments"), teacher.email(), body, "can_grade_write").andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("NOT_YOUR_SUBJECT"));
		jdbc.update("INSERT INTO classroom_subject_teachers (establishment_id, academic_year_id, school_class_id, subject_id, classroom_id, employee_id) "
			+ "VALUES (?, ?, ?, ?, ?, ?)", school.id(), school.yearId(), school.classId(), school.subjectId(), room, teacher.id());
		String id = JsonPath.read(world.send(post(url + "/classrooms/" + room + "/assessments"), teacher.email(), body, "can_grade_write")
			.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
		scores(id, 0, "10", "11").andExpect(status().isOk());
		scores(id, 0, "18", "18").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SCORES_CHANGED"));
		scores(id, 1, "21", null).andExpect(status().isBadRequest());
		world.send(put(url + "/assessments/" + id + "/scores"), teacher.email(), "{\"expectedVersion\":1,\"scores\":[{\"studentId\":\"" + awa
			+ "\",\"score\":null,\"absent\":true}]}", "can_grade_write").andExpect(status().isOk()).andExpect(jsonPath("$.assessment.recordedScores").value(2));
		admin(get(url + "/classrooms/" + room + "/results/" + first), null).andExpect(jsonPath("$.cards[?(@.studentId=='" + awa + "')].average").value((Object) null))
			.andExpect(jsonPath("$.cards[?(@.studentId=='" + paul + "')].average").value(11.0));
		world.send(post(url + "/classrooms/" + room + "/results/" + first + "/publication"), teacher.email(), null, "can_grade_write").andExpect(status().isForbidden());
		var outsider = world.employee(world.school());
		world.send(get(url + "/settings"), outsider.email(), null, "can_grade_read").andExpect(status().isForbidden());

		context.getBean(SchoolModuleRepository.class).save(school.id(), SchoolModule.GRADES, false, "admin-tech", java.time.Instant.now());
		admin(get(url + "/settings"), null).andExpect(status().isForbidden());
	}

	private UUID cardOf(UUID student) {
		return jdbc.queryForObject("SELECT id FROM report_cards WHERE student_id = ?", UUID.class, student);
	}

	private String settings(String id, String firstWeight, String secondWeight) {
		return "{\"scale\":20,\"passingAverage\":10,\"mentions\":[{\"minimum\":14,\"label\":\"Bien\"},{\"minimum\":0,\"label\":\"Autre\"}],\"terms\":[{\"id\":"
			+ (id == null ? "null" : "\"" + id + "\"") + ",\"name\":\"Trimestre 1\",\"periods\":[{\"periodId\":\"" + first + "\",\"weight\":" + firstWeight
			+ "},{\"periodId\":\"" + second + "\",\"weight\":" + secondWeight + "}]}]}";
	}

	private String body(UUID period) {
		return "{\"subjectId\":\"" + school.subjectId() + "\",\"periodId\":\"" + period
			+ "\",\"title\":\"Devoir\",\"assessedOn\":\"2025-09-20\",\"maxScore\":20,\"weight\":1}";
	}

	private String assessment(UUID period) throws Exception {
		return JsonPath.read(admin(post(url + "/classrooms/" + room + "/assessments"), body(period)).andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString(), "$.id");
	}

	private ResultActions scores(String assessment, int version, String awaScore, String paulScore) throws Exception {
		return admin(put(url + "/assessments/" + assessment + "/scores"), "{\"expectedVersion\":" + version + ",\"scores\":[{\"studentId\":\"" + awa
			+ "\",\"score\":" + awaScore + "},{\"studentId\":\"" + paul + "\",\"score\":" + paulScore + "}]}");
	}

	private ResultActions admin(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request, String json) throws Exception {
		return world.send(request, "admin-tech", json, "can_grade_read", "can_grade_write", "can_grade_configure", "can_grade_publish");
	}
}
