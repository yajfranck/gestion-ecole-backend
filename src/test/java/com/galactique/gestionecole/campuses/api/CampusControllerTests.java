package com.galactique.gestionecole.campuses.api;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.employees.domain.EmployeeRepository;
import com.galactique.gestionecole.enrollments.domain.EnrollmentRepository;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.establishments.domain.EstablishmentType;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.licenses.domain.LicenseFeature;
import com.galactique.gestionecole.positions.domain.PositionRepository;
import com.galactique.gestionecole.schoolclasses.application.CreateSchoolClassCommand;
import com.galactique.gestionecole.schoolclasses.application.SchoolCatalogApplicationService;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYearRepository;
import com.galactique.gestionecole.security.domain.SecurityAccountProvisioner;
import com.galactique.gestionecole.students.domain.StudentRepository;
import com.galactique.gestionecole.support.LicensedEstablishmentFixture;
import com.jayway.jsonpath.JsonPath;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:campus_tests;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("local")
class CampusControllerTests {
	private static final EmployeeActor ACTOR = new EmployeeActor("admin-tech");

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired EstablishmentRepository schools;
	@Autowired LicenseApplicationService licenses;
	@Autowired AcademicYearRepository years;
	@Autowired SchoolCatalogApplicationService catalog;
	@Autowired StudentRepository students;
	@Autowired EnrollmentRepository enrollments;
	@Autowired PositionRepository positions;
	@Autowired EmployeeRepository employees;
	@Autowired SecurityAccountProvisioner accounts;

	@Test
	void campusesAreCreatedCorrectedAndArchived() throws Exception {
		UUID school = multiCampusSchool();
		String campus = createCampus(school, " nord ", "Campus Nord");
		send(post(base(school)), "{\"code\":\"NORD\",\"name\":\"Autre\"}", "can_campus_create").andExpect(status().isConflict());
		send(post(base(school)), "{\"code\":\"SUD\",\"name\":\" \"}", "can_campus_create").andExpect(status().isBadRequest());

		send(patch(base(school) + "/" + campus), "{\"city\":\"Douala\",\"phone\":\"677000000\"}", "can_campus_update")
			.andExpect(status().isOk()).andExpect(jsonPath("$.code").value("NORD")).andExpect(jsonPath("$.name").value("Campus Nord"))
			.andExpect(jsonPath("$.address").value("Rue 1")).andExpect(jsonPath("$.city").value("Douala"));
		send(patch(base(school) + "/" + campus), "{\"phone\":\"\"}", "can_campus_update")
			.andExpect(status().isOk()).andExpect(jsonPath("$.phone").value(nullValue()));

		send(delete(base(school) + "/" + campus), null, "can_campus_delete").andExpect(status().isNoContent());
		send(get(base(school)), null, "can_campus_read").andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
		send(get(base(school) + "?includeArchived=true"), null, "can_campus_read").andExpect(jsonPath("$[0].enabled").value(false));
		send(patch(base(school) + "/" + campus), "{\"name\":\"X\"}", "can_campus_update").andExpect(status().isNotFound());
	}

	@Test
	void permissionScopeAndLicenseAreEachRequired() throws Exception {
		UUID school = multiCampusSchool();
		UUID otherSchool = multiCampusSchool();
		String otherCampus = createCampus(otherSchool, "NORD", "Campus Nord");
		send(get(base(school)), null, "can_campus_create").andExpect(status().isForbidden());
		send(post(base(school)), "{\"code\":\"A\",\"name\":\"A\"}", "can_campus_read").andExpect(status().isForbidden());
		send(delete(base(school) + "/" + otherCampus), null, "can_campus_delete").andExpect(status().isNotFound());

		String email = "campus-" + UUID.randomUUID() + "@example.org";
		UUID account = accounts.createEmployeeAccount(email, "campus-password-21", Set.of("ESTABLISHMENT_ADMIN"));
		var position = positions.save(school, "Direction", Set.of("ESTABLISHMENT_ADMIN"));
		employees.attachUserAccount(employees.save("E1", "Cam", "Pus", email, position.id(), Set.of()).id(), account);
		mvc.perform(get(base(school)).with(user(email).authorities(new SimpleGrantedAuthority("can_campus_read")))).andExpect(status().isOk());
		mvc.perform(get(base(otherSchool)).with(user(email).authorities(new SimpleGrantedAuthority("can_campus_read")))).andExpect(status().isNotFound());

		UUID standard = LicensedEstablishmentFixture.create(schools, licenses, code(), "Standard School").id();
		send(get(base(standard)), null, "can_campus_read").andExpect(status().isForbidden());
		send(post(base(standard)), "{\"code\":\"A\",\"name\":\"A\"}", "can_campus_create").andExpect(status().isForbidden());
	}

	@Test
	void classroomsJoinAndLeaveACampusAndTheSummaryFollows() throws Exception {
		UUID school = multiCampusSchool();
		String north = createCampus(school, "NORD", "Campus Nord");
		String south = createCampus(school, "SUD", "Campus Sud");
		UUID year = years.save(school, "2030-2031", LocalDate.of(2030, 9, 1), LocalDate.of(2031, 6, 30)).id();
		UUID schoolClass = catalog.createClass(school, new CreateSchoolClassCommand("6", "Sixième", null), ACTOR).id();
		String rooms = "/api/v1/establishments/" + school + "/school-years/" + year + "/classes/" + schoolClass + "/classrooms";
		String room = JsonPath.read(send(post(rooms), "{\"code\":\"A\",\"name\":\"A\",\"maxStudents\":30,\"campusId\":\"" + north + "\"}",
			"can_school_class_create").andExpect(status().isCreated()).andExpect(jsonPath("$.campusId").value(north))
			.andExpect(jsonPath("$.campusName").value("Campus Nord")).andReturn().getResponse().getContentAsString(), "$.id");
		send(post(rooms), "{\"code\":\"B\",\"name\":\"B\",\"maxStudents\":20}", "can_school_class_create")
			.andExpect(status().isCreated()).andExpect(jsonPath("$.campusId").value(nullValue()));
		var student = students.save(school, "Ada", "Campus");
		enrollments.save(school, student.id(), year, schoolClass, UUID.fromString(room), false, "admin-tech");
		var unassigned = students.save(school, "Bob", "Campus");
		enrollments.save(school, unassigned.id(), year, schoolClass, null, false, "admin-tech");

		send(get(base(school) + "/summary?academicYearId=" + year), null, "can_campus_read").andExpect(status().isOk())
			.andExpect(jsonPath("$", hasSize(3)))
			.andExpect(jsonPath("$[0].campusId").value(north)).andExpect(jsonPath("$[0].classroomCount").value(1))
			.andExpect(jsonPath("$[0].capacity").value(30)).andExpect(jsonPath("$[0].enrolledCount").value(1))
			.andExpect(jsonPath("$[1].campusId").value(south)).andExpect(jsonPath("$[1].classroomCount").value(0))
			.andExpect(jsonPath("$[1].capacity").value(nullValue()))
			.andExpect(jsonPath("$[2].campusId").value(nullValue())).andExpect(jsonPath("$[2].capacity").value(20))
			.andExpect(jsonPath("$[2].enrolledCount").value(1));
		send(get(base(school) + "/summary?academicYearId=" + UUID.randomUUID()), null, "can_campus_read").andExpect(status().isNotFound());

		send(delete(base(school) + "/" + north), null, "can_campus_delete").andExpect(status().isConflict());
		send(patch(rooms + "/" + room), "{\"campusId\":\"" + south + "\",\"clearCampus\":true}", "can_school_class_update")
			.andExpect(status().isBadRequest());
		send(patch(rooms + "/" + room), "{\"campusId\":\"" + south + "\"}", "can_school_class_update")
			.andExpect(status().isOk()).andExpect(jsonPath("$.campusName").value("Campus Sud"));
		send(delete(base(school) + "/" + north), null, "can_campus_delete").andExpect(status().isNoContent());
		send(patch(rooms + "/" + room), "{\"campusId\":\"" + north + "\"}", "can_school_class_update").andExpect(status().isNotFound());
		send(patch(rooms + "/" + room), "{\"name\":\"Salle A\"}", "can_school_class_update")
			.andExpect(jsonPath("$.campusId").value(south));
		send(patch(rooms + "/" + room), "{\"clearCampus\":true}", "can_school_class_update")
			.andExpect(status().isOk()).andExpect(jsonPath("$.campusId").value(nullValue())).andExpect(jsonPath("$.name").value("Salle A"));
		String foreign = createCampus(multiCampusSchool(), "EST", "Campus Est");
		send(patch(rooms + "/" + room), "{\"campusId\":\"" + foreign + "\"}", "can_school_class_update").andExpect(status().isNotFound());
	}

	@Test
	void aSchoolWithoutTheFeatureKeepsManagingItsClassrooms() throws Exception {
		UUID school = LicensedEstablishmentFixture.create(schools, licenses, code(), "Standard School").id();
		UUID year = years.save(school, "2030-2031", LocalDate.of(2030, 9, 1), LocalDate.of(2031, 6, 30)).id();
		UUID schoolClass = catalog.createClass(school, new CreateSchoolClassCommand("6", "Sixième", null), ACTOR).id();
		String rooms = "/api/v1/establishments/" + school + "/school-years/" + year + "/classes/" + schoolClass + "/classrooms";
		send(post(rooms), "{\"code\":\"A\",\"name\":\"A\",\"maxStudents\":30}", "can_school_class_create").andExpect(status().isCreated());
		send(post(rooms), "{\"code\":\"B\",\"name\":\"B\",\"maxStudents\":30,\"campusId\":\"" + UUID.randomUUID() + "\"}",
			"can_school_class_create").andExpect(status().isForbidden());
		assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM classrooms WHERE establishment_id = ?", Integer.class, school));
	}

	@Test
	void theYearRolloverKeepsAnActiveCampusAndDropsAnArchivedOne() throws Exception {
		UUID school = multiCampusSchool();
		String email = "rollover-" + UUID.randomUUID() + "@example.org";
		UUID account = accounts.createEmployeeAccount(email, "campus-password-21", Set.of("STAFF"));
		var position = positions.save(school, "Direction", Set.of("STAFF"));
		employees.attachUserAccount(employees.save("E1", "Cam", "Pus", email, position.id(), Set.of()).id(), account);
		UUID north = UUID.fromString(createCampus(school, "NORD", "Campus Nord"));
		UUID south = UUID.fromString(createCampus(school, "SUD", "Campus Sud"));
		UUID source = years.save(school, "2024-2025", LocalDate.of(2024, 9, 1), LocalDate.of(2025, 6, 30)).id();
		UUID target = years.save(school, "2025-2026", LocalDate.of(2025, 9, 1), LocalDate.of(2026, 6, 30)).id();
		UUID schoolClass = catalog.createClass(school, new CreateSchoolClassCommand("6", "Sixième", null), ACTOR).id();
		var kept = catalog.createClassroom(school, source, schoolClass, "A", "A", 30, north, ACTOR);
		var dropped = catalog.createClassroom(school, source, schoolClass, "B", "B", 30, south, ACTOR);
		send(delete(base(school) + "/" + south), null, "can_campus_delete").andExpect(status().isNoContent());

		var caller = user(email).authorities(new SimpleGrantedAuthority("can_school_year_rollover"));
		String url = "/api/v1/establishments/" + school + "/school-years/" + target + "/classrooms/rollover";
		mvc.perform(get(url).with(caller)).andExpect(status().isOk())
			.andExpect(jsonPath("$.classrooms[0].classroom.campusName").value("Campus Nord"));
		mvc.perform(post(url).with(caller).contentType(MediaType.APPLICATION_JSON).content("{\"sourceAcademicYearId\":\"" + source
			+ "\",\"classroomIds\":[\"" + kept.id() + "\",\"" + dropped.id() + "\"]}")).andExpect(status().isOk());
		var copies = catalog.findClassrooms(school, target, schoolClass, ACTOR);
		assertEquals(north, copies.get(0).campusId());
		assertEquals(null, copies.get(1).campusId());
	}

	private UUID multiCampusSchool() {
		UUID school = schools.save(code(), "Campus School", Set.of(EstablishmentType.PRIMAIRE)).id();
		var offer = licenses.createOffer("MC-" + UUID.randomUUID().toString().substring(0, 8), "Multi-campus", EnumSet.allOf(LicenseFeature.class));
		licenses.assign(school, offer.id(), null, null, "TEST_FIXTURE");
		return school;
	}

	private static String code() {
		return "CAMP-" + UUID.randomUUID().toString().substring(0, 8);
	}

	private static String base(UUID school) {
		return "/api/v1/establishments/" + school + "/campuses";
	}

	private String createCampus(UUID school, String code, String name) throws Exception {
		return JsonPath.read(send(post(base(school)), "{\"code\":\"" + code + "\",\"name\":\"" + name + "\",\"address\":\"Rue 1\"}",
			"can_campus_create").andExpect(status().isCreated()).andExpect(jsonPath("$.enabled").value(true))
			.andReturn().getResponse().getContentAsString(), "$.id");
	}

	private ResultActions send(MockHttpServletRequestBuilder request, String body, String permission) throws Exception {
		request.with(user("admin-tech").authorities(new SimpleGrantedAuthority(permission)));
		return mvc.perform(body == null ? request : request.contentType(MediaType.APPLICATION_JSON).content(body));
	}
}
