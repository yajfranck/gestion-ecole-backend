package com.galactique.gestionecole.exams.api;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.galactique.gestionecole.modules.domain.SchoolModule;
import com.galactique.gestionecole.modules.domain.SchoolModuleRepository;
import com.galactique.gestionecole.support.SchoolWorld;
import com.jayway.jsonpath.JsonPath;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
class ExamTests {
	@Autowired
	private ApplicationContext context;
	@Autowired
	private JdbcTemplate jdbc;

	private SchoolWorld world;
	private SchoolWorld.School school;
	private String url;

	@BeforeEach
	void setUp() {
		world = new SchoolWorld(context);
		school = world.school();
		url = school.yearUrl() + "/exam-sessions";
	}

	@Test
	void registersCandidatesTracksFilesAndExportsAListSafeForSpreadsheets() throws Exception {
		UUID awa = world.student(school);
		UUID paul = world.student(school);
		jdbc.update("UPDATE students SET last_name = '=HYPERLINK(1)', national_student_number = 'N-77' WHERE id = ?", awa);
		String session = admin(post(url), session("BEPC 2026", "{\"label\":\"Acte de naissance\"}")).andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString();
		String one = url + "/" + JsonPath.read(session, "$.id");
		String document = JsonPath.read(session, "$.documents[0].id");
		admin(post(url), session("bepc 2026", "")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NAME_TAKEN"));

		admin(get(one + "/eligible-students").param("schoolClassId", school.classId().toString()), null).andExpect(jsonPath("$", hasSize(2)));
		String both = "{\"studentIds\":[\"" + awa + "\",\"" + paul + "\"]}";
		String candidates = admin(post(one + "/candidates"), both).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(2)))
			.andExpect(jsonPath("$[0].fees").value((Object) null)).andReturn().getResponse().getContentAsString();
		admin(post(one + "/candidates"), both).andExpect(jsonPath("$", hasSize(2)));
		admin(get(one + "/eligible-students").param("schoolClassId", school.classId().toString()), null).andExpect(jsonPath("$", hasSize(0)));
		admin(delete(one), null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SESSION_HAS_CANDIDATES"));

		String awaUrl = one + "/candidates/" + id(candidates, awa);
		String paulUrl = one + "/candidates/" + id(candidates, paul);
		admin(put(awaUrl), candidate(document, "C-1", "ADMITTED")).andExpect(status().isOk()).andExpect(jsonPath("$.receivedDocumentIds[0]").value(document))
			.andExpect(jsonPath("$.mention").value("Bien"));
		admin(put(paulUrl), candidate(document, "C-1", "PENDING")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CANDIDATE_NUMBER_TAKEN"));
		admin(put(paulUrl), candidate(UUID.randomUUID().toString(), "C-2", "PENDING")).andExpect(status().isBadRequest());
		admin(put(paulUrl), candidate(document, "C-2", "PENDING")).andExpect(jsonPath("$.mention").value((Object) null));
		admin(put(one), session("BEPC 2026", "")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DOCUMENT_RECEIVED"));
		admin(put(one), session("BEPC blanc", "{\"id\":\"" + document + "\",\"label\":\"Acte certifié\"}")).andExpect(status().isOk())
			.andExpect(jsonPath("$.candidates").value(2)).andExpect(jsonPath("$.admitted").value(1)).andExpect(jsonPath("$.submitted").value(2));
		admin(get(one + "/candidates/export"), null).andExpect(status().isOk()).andExpect(content().string(containsString("\"'=HYPERLINK(1)\"")))
			.andExpect(content().string(containsString("\"N-77\""))).andExpect(content().string(containsString("\"Acte certifié\"")));

		admin(delete(awaUrl), null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CANDIDATE_HAS_RESULT"));
		admin(delete(paulUrl), null).andExpect(status().isNoContent());
	}

	@Test
	void showsExamFeesOnlyToThoseWhoMayReadTuition() throws Exception {
		UUID awa = world.student(school);
		String one = url + "/" + JsonPath.read(admin(post(url), session("CEP", "")).andReturn().getResponse().getContentAsString(), "$.id");
		admin(post(one + "/candidates"), "{\"studentIds\":[\"" + awa + "\"]}").andExpect(status().isOk());
		UUID fee = UUID.randomUUID();
		var now = java.sql.Timestamp.from(java.time.Instant.now());
		context.getBean(com.galactique.gestionecole.tuition.application.TuitionFeeTypeProvisioningService.class).provisionDefaults(school.id());
		jdbc.update("INSERT INTO tuition_fee_definitions (id, establishment_id, academic_year_id, name, amount, currency, due_date, created_at, fee_type_id) "
			+ "SELECT ?, ?, ?, 'Examen', 5000, 'XAF', DATE '2026-01-01', ?, id FROM tuition_fee_types WHERE establishment_id = ? AND code = 'EXAMEN'",
			fee, school.id(), school.yearId(), now, school.id());
		jdbc.update("INSERT INTO student_fee_charges (id, fee_id, establishment_id, academic_year_id, student_id, student_number, student_first_name, student_last_name, name, amount, currency, due_date, created_at) "
			+ "VALUES (?, ?, ?, ?, ?, 'x', 'x', 'x', 'Examen', 5000, 'XAF', DATE '2026-01-01', ?)", UUID.randomUUID(), fee, school.id(), school.yearId(), awa, now);
		world.send(get(one + "/candidates"), "admin-tech", null, "can_exam_read", "can_tuition_read").andExpect(status().isOk())
			.andExpect(jsonPath("$[0].fees[0].billed").value(5000.0)).andExpect(jsonPath("$[0].fees[0].paid").value(0));
		admin(get(one + "/candidates"), null).andExpect(jsonPath("$[0].fees").value((Object) null));
	}

	@Test
	void staysInsideTheSchoolAndItsModule() throws Exception {
		String id = JsonPath.read(admin(post(url), session("GCE", "")).andReturn().getResponse().getContentAsString(), "$.id");
		var other = world.school();
		UUID stranger = world.student(other);
		admin(get(other.yearUrl() + "/exam-sessions/" + id + "/candidates"), null).andExpect(status().isNotFound());
		admin(post(url + "/" + id + "/candidates"), "{\"studentIds\":[\"" + stranger + "\"]}").andExpect(status().isNotFound());
		world.send(get(url), world.employee(other).email(), null, "can_exam_read").andExpect(status().isForbidden());
		world.send(post(url), world.employee(school).email(), session("X", ""), "can_exam_read").andExpect(status().isForbidden());
		context.getBean(SchoolModuleRepository.class).save(school.id(), SchoolModule.EXAMS, false, "admin-tech", java.time.Instant.now());
		admin(get(url), null).andExpect(status().isForbidden());
	}

	private ResultActions admin(MockHttpServletRequestBuilder request, String json) throws Exception {
		return world.send(request, "admin-tech", json, "can_exam_read", "can_exam_write");
	}

	private static String id(String candidates, UUID student) {
		return ((net.minidev.json.JSONArray) JsonPath.read(candidates, "$[?(@.student.id=='" + student + "')].id")).getFirst().toString();
	}

	private static String session(String name, String documents) {
		return "{\"type\":\"BEPC\",\"name\":\"" + name + "\",\"registrationDeadline\":\"2026-01-31\",\"startsOn\":\"2026-06-01\",\"documents\":[" + documents + "]}";
	}

	private static String candidate(String document, String number, String result) {
		return "{\"receivedDocumentIds\":[\"" + document + "\"],\"candidateNumber\":\"" + number
			+ "\",\"center\":\"Lycée A\",\"series\":null,\"submittedOn\":\"2026-01-10\",\"result\":\"" + result + "\",\"mention\":\"Bien\"}";
	}
}
