package com.galactique.gestionecole.shared;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;

import com.galactique.gestionecole.attendance.domain.AttendanceRepository;
import com.galactique.gestionecole.attendance.domain.AttendanceStatus;
import com.galactique.gestionecole.employees.application.EmployeeInvitationMailer;
import com.galactique.gestionecole.employees.domain.EmployeeRepository;
import com.galactique.gestionecole.positions.domain.PositionRepository;
import com.galactique.gestionecole.enrollments.domain.EnrollmentRepository;
import com.galactique.gestionecole.schoolclasses.application.CreateSchoolClassCommand;
import com.galactique.gestionecole.schoolclasses.application.SchoolCatalogApplicationService;
import com.galactique.gestionecole.students.domain.StudentRepository;
import com.galactique.gestionecole.support.SchoolWorld;
import com.galactique.gestionecole.support.SchoolWorld.School;

/** Les tableaux filtrables sont recherchés, triés et paginés par le serveur. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:server_side_search_tests;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("local")
class ServerSideSearchTests {
	private static final String ADMIN = "admin-tech";
	private static final List<String> INVALID = List.of("size=0", "size=101", "page=-1");
	@Autowired ApplicationContext context;
	@Autowired EmployeeRepository employees;
	@Autowired PositionRepository positions;
	@Autowired StudentRepository students;
	@Autowired EnrollmentRepository enrollments;
	@Autowired AttendanceRepository attendance;
	@Autowired SchoolCatalogApplicationService catalog;
	@MockitoBean EmployeeInvitationMailer mailer;
	private SchoolWorld world;

	@BeforeEach
	void setUp() { world = new SchoolWorld(context); }

	private ResultActions search(String url, String permission) throws Exception {
		return world.send(get(url), ADMIN, null, permission);
	}

	@Test
	void employeesAreSearchedByNameEmailAndNumber() throws Exception {
		School school = world.school();
		var position = positions.save(school.id(), "Enseignant", Set.of("STAFF"));
		for (String name : List.of("Zoé", "Awa", "Léa")) {
			employees.save("MAT_" + name, name, "Diallo", name.toLowerCase().charAt(0) + UUID.randomUUID().toString() + "@example.org", position.id(), Set.of("STAFF"));
		}
		employees.save("AUTRE", "Paul", "Biko", "paul_b@example.org", position.id(), Set.of("STAFF"));
		String url = school.url() + "/employees/search?";
		search(url, "can_employee_read").andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(4))
			.andExpect(jsonPath("$.content[*].firstName", contains("Paul", "Awa", "Léa", "Zoé"))).andExpect(jsonPath("$.content[0].positionId").value(position.id().toString()));
		search(url + "search=diallo&size=2&page=1", "can_employee_read").andExpect(jsonPath("$.content", hasSize(1)))
			.andExpect(jsonPath("$.totalPages").value(2)).andExpect(jsonPath("$.last").value(true));
		for (String one : List.of("AWA DIALLO", "diallo awa", "mat_awa", "paul_b", "autre")) {
			search(url + "search=" + one.strip(), "can_employee_read").andExpect(jsonPath("$.totalElements").value(1));
		}
		search(url + "search=%", "can_employee_read").andExpect(jsonPath("$.totalElements").value(0));
		for (String invalid : INVALID) { search(url + invalid, "can_employee_read").andExpect(status().isBadRequest()); }
		search(url + "search=" + "a".repeat(101), "can_employee_read").andExpect(status().isBadRequest());
		search(url, "can_position_read").andExpect(status().isForbidden());
		search(world.school().url() + "/employees/search", "can_employee_read").andExpect(jsonPath("$.totalElements").value(0));
	}

	@Test
	void employeeNumbersAreAlwaysAssignedByTheServer() throws Exception {
		School school = world.school();
		var position = positions.save(school.id(), "Secrétaire", Set.of("STAFF"));
		var numbers = new java.util.HashSet<String>();
		for (int index = 0; index < 2; index++) {
			String email = "auto-" + UUID.randomUUID() + "@example.org";
			// Un matricule transmis par un ancien client est ignoré.
			world.send(post(school.url() + "/employees"), ADMIN, "{\"employeeNumber\":\"CHOISI\",\"firstName\":\"Ada\",\"lastName\":\"Auto\",\"email\":\"" + email
				+ "\",\"positionId\":\"" + position.id() + "\"}", "can_employee_create").andExpect(status().isCreated());
			var employee = employees.findByEmailAndEstablishmentId(email, school.id()).orElseThrow();
			assertTrue(employee.employeeNumber().matches("EMP-\\d{8}"), employee.employeeNumber());
			numbers.add(employee.employeeNumber());
			world.send(patch(school.url() + "/employees/" + employee.id()), ADMIN, "{\"employeeNumber\":\"CHOISI\",\"firstName\":\"Eve\"}", "can_employee_update")
				.andExpect(status().isOk()).andExpect(jsonPath("$.firstName").value("Eve")).andExpect(jsonPath("$.employeeNumber").value(employee.employeeNumber()));
		}
		assertEquals(2, numbers.size());
		// Un numéro déjà pris dans l'école est sauté.
		String next = employees.nextEmployeeNumber(school.id());
		String taken = String.format("EMP-%08d", Long.parseLong(next.substring(4)) + 1);
		employees.save(taken, "Ancien", "Matricule", UUID.randomUUID() + "@example.org", position.id(), Set.of("STAFF"));
		assertNotEquals(taken, employees.nextEmployeeNumber(school.id()));
	}

	@Test
	void classesAreSearchedAndFilteredBySeries() throws Exception {
		School school = world.school();
		for (String code : List.of("TC", "TD", "PC")) {
			catalog.createClass(school.id(), new CreateSchoolClassCommand(code, (code.startsWith("T") ? "Terminale " : "Première ") + code.charAt(1), code.substring(1)), SchoolWorld.PLATFORM);
		}
		String url = school.url() + "/classes/search?academicYearId=" + school.yearId();
		search(url, "can_school_class_read").andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(4));
		search(url + "&search=terminale", "can_school_class_read").andExpect(jsonPath("$.content[*].code", contains("TC", "TD")));
		search(url + "&series=C", "can_school_class_read").andExpect(jsonPath("$.content[*].code", contains("PC", "TC")));
		search(url + "&series=C&search=term&size=1", "can_school_class_read").andExpect(jsonPath("$.totalElements").value(1));
		search(url + "&search=_", "can_school_class_read").andExpect(jsonPath("$.totalElements").value(0));
		// Les accents sont ignorés dans les deux sens.
		search(url + "&search=PREMIERE", "can_school_class_read").andExpect(jsonPath("$.content[*].code", contains("PC")));
		search(url + "&search=términale", "can_school_class_read").andExpect(jsonPath("$.totalElements").value(2));
		search(url + "&search=sixième", "can_school_class_read").andExpect(jsonPath("$.content[0].classroomCount").value(1));
		search(school.url() + "/classes/series", "can_school_class_read").andExpect(status().isOk()).andExpect(jsonPath("$", contains("C", "D")));
		for (String invalid : INVALID) { search(url + "&" + invalid, "can_school_class_read").andExpect(status().isBadRequest()); }
		search(url, "can_subject_read").andExpect(status().isForbidden());
	}

	@Test
	void aClassRosterIsSearchedAndPaged() throws Exception {
		School school = world.school();
		for (String name : List.of("Ada", "Bob", "Cleo")) { world.enroll(school, students.save(school.id(), name, "Roster").id(), school.classId()); }
		UUID cancelled = students.save(school.id(), "Dan", "Roster").id();
		world.enroll(school, cancelled, school.classId());
		enrollments.cancel(enrollments.findByEstablishmentIdAndAcademicYearIdAndStudentId(school.id(), school.yearId(), cancelled).orElseThrow(),
			java.time.Instant.now(), ADMIN, "Départ");
		String url = school.yearUrl() + "/classes/" + school.classId() + "/students/search?";
		search(url + "size=2", "can_enrollment_read").andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(3))
			.andExpect(jsonPath("$.content[*].firstName", contains("Ada", "Bob")));
		search(url + "search=roster cleo", "can_enrollment_read").andExpect(jsonPath("$.content[*].firstName", contains("Cleo")));
		search(url + "search=dan", "can_enrollment_read").andExpect(jsonPath("$.totalElements").value(0));
		// Bob n'a pas de salle : les filtres séparent les élèves d'une salle et ceux à rattacher.
		var jdbc = world.bean(org.springframework.jdbc.core.JdbcTemplate.class);
		UUID room = jdbc.queryForObject("SELECT id FROM classrooms WHERE school_class_id = ?", UUID.class, school.classId());
		jdbc.update("UPDATE enrollments SET classroom_id = ? WHERE student_id IN (SELECT id FROM students WHERE establishment_id = ? AND first_name <> 'Bob')", room, school.id());
		search(url + "classroomId=" + room, "can_enrollment_read").andExpect(jsonPath("$.content[*].firstName", contains("Ada", "Cleo")))
			.andExpect(jsonPath("$.content[0].classroomName").value("A"));
		search(url + "withoutClassroom=true", "can_enrollment_read").andExpect(jsonPath("$.content[*].firstName", contains("Bob")))
			.andExpect(jsonPath("$.content[0].classroomId").isEmpty());
		for (String invalid : INVALID) { search(url + invalid, "can_enrollment_read").andExpect(status().isBadRequest()); }
		search(school.yearUrl() + "/classes/" + UUID.randomUUID() + "/students/search", "can_enrollment_read").andExpect(status().isNotFound());
		search(url, "can_student_read").andExpect(status().isForbidden());
	}

	@Test
	void attendanceIsPagedAndKeepsRecordsFromACancelledEnrollment() throws Exception {
		School school = world.school();
		UUID student = world.student(school);
		var guardian = world.guardian(student);
		var first = enrollments.findByEstablishmentIdAndAcademicYearIdAndStudentId(school.id(), school.yearId(), student).orElseThrow();
		LocalDate day = LocalDate.of(2026, 10, 5);
		for (int index = 0; index < 3; index++) { attendance.save(first.id(), day.plusDays(index), AttendanceStatus.PRESENT, false, null, null, ADMIN); }
		enrollments.cancel(first, java.time.Instant.now(), ADMIN, "Départ");
		world.enroll(school, student, school.classId());
		var second = enrollments.findByEstablishmentIdAndAcademicYearIdAndStudentId(school.id(), school.yearId(), student).orElseThrow();
		assertNotEquals(first.id(), second.id());
		attendance.save(second.id(), day.plusDays(10), AttendanceStatus.LATE, false, null, null, ADMIN);
		String period = "from=2026-10-01&to=2026-10-31";
		String url = school.yearUrl() + "/students/" + student + "/attendance/search?" + period;
		search(url + "&size=2", "can_attendance_read").andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(4))
			.andExpect(jsonPath("$.content[0].status").value("LATE")).andExpect(jsonPath("$.totalPages").value(2));
		search(school.yearUrl() + "/students/" + student + "/attendance/search?from=2026-10-05&to=2026-10-06", "can_attendance_read").andExpect(jsonPath("$.totalElements").value(2));
		search(url + "&size=0", "can_attendance_read").andExpect(status().isBadRequest());
		search(school.yearUrl() + "/students/" + student + "/attendance?" + period, "can_attendance_read").andExpect(jsonPath("$.records", hasSize(4)));

		String child = school.url() + "/guardians/me/children/" + student + "/school-years/" + school.yearId() + "/attendance/search?" + period;
		world.send(get(child + "&size=3&page=1"), guardian.email(), null, "can_guardian_read_children").andExpect(status().isOk())
			.andExpect(jsonPath("$.content", hasSize(1))).andExpect(jsonPath("$.last").value(true));
		world.send(get(child), world.guardian(world.student(school)).email(), null, "can_guardian_read_children").andExpect(status().isNotFound());
	}
}
