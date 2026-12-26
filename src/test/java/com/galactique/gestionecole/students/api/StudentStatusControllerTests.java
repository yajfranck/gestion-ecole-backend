package com.galactique.gestionecole.students.api;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.schoolclasses.application.CreateSchoolClassCommand;
import com.galactique.gestionecole.schoolclasses.application.SchoolCatalogApplicationService;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYearRepository;
import com.galactique.gestionecole.support.LicensedEstablishmentFixture;
import com.jayway.jsonpath.JsonPath;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:student_status_tests;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("local")
class StudentStatusControllerTests {
	private static final EmployeeActor ACTOR = new EmployeeActor("admin-tech");
	private static final String STATUS = "can_student_status_update";

	@Autowired MockMvc mvc;
	@Autowired EstablishmentRepository schools;
	@Autowired LicenseApplicationService licenses;
	@Autowired AcademicYearRepository years;
	@Autowired SchoolCatalogApplicationService catalog;

	private record Fixture(UUID school, UUID year, UUID nextYear, UUID schoolClass, String student) {
		String students() { return "/api/v1/establishments/" + school + "/students"; }
		String record() { return students() + "/" + student; }
		String enrollments(UUID yearId) { return "/api/v1/establishments/" + school + "/school-years/" + yearId + "/enrollments"; }
	}

	private Fixture fixture() throws Exception {
		UUID school = LicensedEstablishmentFixture.create(schools, licenses, "STA-" + UUID.randomUUID().toString().substring(0, 8), "Status School").id();
		UUID year = years.save(school, "2030-2031", LocalDate.of(2030, 9, 1), LocalDate.of(2031, 6, 30)).id();
		UUID nextYear = years.save(school, "2031-2032", LocalDate.of(2031, 9, 1), LocalDate.of(2032, 6, 30)).id();
		UUID schoolClass = catalog.createClass(school, new CreateSchoolClassCommand("6", "Sixième", null), ACTOR).id();
		catalog.createClassroom(school, year, schoolClass, "A", "A", 30, ACTOR);
		catalog.createClassroom(school, nextYear, schoolClass, "AA", "A", 30, ACTOR);
		String student = JsonPath.read(send(post("/api/v1/establishments/" + school + "/students"),
			"{\"firstName\":\"Ada\",\"lastName\":\"Statut\"}", "can_student_create").andExpect(status().isCreated())
			.andExpect(jsonPath("$.status").value("PRE_REGISTERED")).andReturn().getResponse().getContentAsString(), "$.id");
		return new Fixture(school, year, nextYear, schoolClass, student);
	}

	@Test
	void enrollmentsActivateTheRecordUntilTheLastOneIsCancelled() throws Exception {
		var f = fixture();
		String first = enroll(f, f.year());
		String second = enroll(f, f.nextYear());
		expectStatus(f, "ACTIVE");
		cancel(f, f.year(), first);
		expectStatus(f, "ACTIVE");
		cancel(f, f.nextYear(), second);
		expectStatus(f, "PRE_REGISTERED");
		send(get(f.record() + "/status-history"), null, "can_student_read").andExpect(status().isOk())
			.andExpect(jsonPath("$[*].toStatus", contains("PRE_REGISTERED", "ACTIVE", "PRE_REGISTERED")))
			.andExpect(jsonPath("$[0].fromStatus").value("ACTIVE")).andExpect(jsonPath("$[2].fromStatus").value(nullValue()))
			.andExpect(jsonPath("$[0].changedBy").value("admin-tech"));
	}

	@Test
	void aDepartureNeedsAReasonAndNoOpenEnrollmentThenBlocksEnrolling() throws Exception {
		var f = fixture();
		change(f, "{\"status\":\"TRANSFERRED\"}").andExpect(status().isBadRequest());
		change(f, "{\"status\":\"LEFT\",\"reason\":\" \"}").andExpect(status().isBadRequest());
		change(f, "{\"status\":\"LEFT\",\"reason\":\"Départ\",\"destinationSchool\":\"École B\"}").andExpect(status().isBadRequest());
		change(f, "{\"reason\":\"Départ\"}").andExpect(status().isBadRequest());
		change(f, "{\"status\":\"UNKNOWN\"}").andExpect(status().isBadRequest());
		change(f, "{\"status\":\"ACTIVE\"}").andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("STUDENT_ACTIVATION_BY_ENROLLMENT_ONLY"));

		String enrollment = enroll(f, f.year());
		String transfer = "{\"status\":\"TRANSFERRED\",\"reason\":\"Déménagement\",\"effectiveDate\":\"2030-12-01\",\"destinationSchool\":\"École B\"}";
		change(f, transfer).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("STUDENT_ACTIVE_ENROLLMENT"));
		change(f, "{\"status\":\"ARCHIVED\"}").andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("STUDENT_ACTIVE_ENROLLMENT"));
		change(f, "{\"status\":\"PRE_REGISTERED\"}").andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("STUDENT_ACTIVE_ENROLLMENT"));
		cancel(f, f.year(), enrollment);
		change(f, "{\"status\":\"PRE_REGISTERED\"}").andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("STUDENT_STATUS_UNCHANGED"));
		change(f, transfer).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("TRANSFERRED"))
			.andExpect(jsonPath("$.enabled").value(true));
		send(get(f.record() + "/status-history"), null, "can_student_read")
			.andExpect(jsonPath("$[0].reason").value("Déménagement")).andExpect(jsonPath("$[0].effectiveDate").value("2030-12-01"))
			.andExpect(jsonPath("$[0].destinationSchool").value("École B"));

		tryEnroll(f, f.nextYear()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STUDENT_REINTEGRATION_REQUIRED"));
		expectStatus(f, "TRANSFERRED");
		change(f, "{\"status\":\"PRE_REGISTERED\"}").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PRE_REGISTERED"));
		enroll(f, f.nextYear());
		expectStatus(f, "ACTIVE");
	}

	@Test
	void anArchivedRecordIsListedByStatusAndCanBeReintegrated() throws Exception {
		var f = fixture();
		send(delete(f.record()), null, "can_student_delete").andExpect(status().isNoContent());
		send(get(f.record()), null, "can_student_read").andExpect(status().isNotFound());
		send(get(f.students()), null, "can_student_read").andExpect(jsonPath("$.content", hasSize(0)));
		send(get(f.students() + "?status=ARCHIVED&search=statut"), null, "can_student_read").andExpect(status().isOk())
			.andExpect(jsonPath("$.content[0].status").value("ARCHIVED")).andExpect(jsonPath("$.content[0].enabled").value(false))
			.andExpect(jsonPath("$.totalElements").value(1));
		send(get(f.students() + "?status=ACTIVE"), null, "can_student_read").andExpect(jsonPath("$.content", hasSize(0)));
		send(get(f.students() + "?status=NOPE"), null, "can_student_read").andExpect(status().isBadRequest());
		change(f, "{\"status\":\"LEFT\",\"reason\":\"Départ\"}").andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("STUDENT_REINTEGRATION_REQUIRED"));
		change(f, "{\"status\":\"PRE_REGISTERED\"}").andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(true));
		expectStatus(f, "PRE_REGISTERED");
	}

	@Test
	void changingAStatusRequiresItsPermissionAndTheRightSchool() throws Exception {
		var f = fixture();
		var other = fixture();
		send(patch(f.record() + "/status"), "{\"status\":\"ARCHIVED\"}", "can_student_update").andExpect(status().isForbidden());
		send(get(f.record() + "/status-history"), null, STATUS).andExpect(status().isForbidden());
		send(patch(other.students() + "/" + f.student() + "/status"), "{\"status\":\"ARCHIVED\"}", STATUS).andExpect(status().isNotFound());
		send(get(other.students() + "/" + f.student() + "/status-history"), null, "can_student_read").andExpect(status().isNotFound());
	}

	private ResultActions change(Fixture f, String body) throws Exception {
		return send(patch(f.record() + "/status"), body, STATUS);
	}

	private void expectStatus(Fixture f, String expected) throws Exception {
		send(get(f.record()), null, "can_student_read").andExpect(status().isOk()).andExpect(jsonPath("$.status").value(expected));
	}

	private ResultActions tryEnroll(Fixture f, UUID year) throws Exception {
		return send(post(f.enrollments(year)), "{\"studentId\":\"" + f.student() + "\",\"schoolClassId\":\"" + f.schoolClass() + "\"}",
			"can_enrollment_create");
	}

	private String enroll(Fixture f, UUID year) throws Exception {
		return JsonPath.read(tryEnroll(f, year).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
	}

	private void cancel(Fixture f, UUID year, String enrollment) throws Exception {
		send(post(f.enrollments(year) + "/" + enrollment + "/cancellation").header("Idempotency-Key", enrollment),
			"{\"reason\":\"Erreur de saisie\"}", "can_enrollment_cancel", "can_payment_schedule_override").andExpect(status().isOk());
	}

	private ResultActions send(MockHttpServletRequestBuilder request, String body, String... permissions) throws Exception {
		request.with(user("admin-tech").authorities(Arrays.stream(permissions).map(SimpleGrantedAuthority::new).toList()));
		return mvc.perform(body == null ? request : request.contentType(MediaType.APPLICATION_JSON).content(body));
	}
}
