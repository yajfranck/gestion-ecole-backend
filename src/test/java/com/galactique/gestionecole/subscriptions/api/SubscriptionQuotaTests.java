package com.galactique.gestionecole.subscriptions.api;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.licenses.domain.LicenseFeature;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYearRepository;
import com.galactique.gestionecole.students.domain.StudentRepository;
import com.galactique.gestionecole.support.SchoolWorld.Person;
import com.galactique.gestionecole.support.SchoolWorld.School;
import com.jayway.jsonpath.JsonPath;

class SubscriptionQuotaTests extends SubscriptionTestSupport {
	private static final String EXCEEDED = "SUBSCRIPTION_QUOTA_EXCEEDED";

	@Test
	void enrollmentsStopAtTheStudentLimitWithoutCountingAStudentTwice() throws Exception {
		School school = world.school();
		UUID enrolled = world.student(school);
		quota(school, ",\"maxActiveStudents\":2");
		UUID second = unenrolled(school);
		enroll(school, school.yearId(), second).andExpect(status().isCreated());
		enroll(school, school.yearId(), unenrolled(school)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(EXCEEDED))
			.andExpect(jsonPath("$.resource").value("ACTIVE_STUDENTS")).andExpect(jsonPath("$.limit").value(2)).andExpect(jsonPath("$.used").value(2));
		assertEquals(2, enrollments(school));

		UUID nextYear = context.getBean(AcademicYearRepository.class).save(school.id(), "Suivante", LocalDate.of(2040, 9, 1), LocalDate.of(2041, 6, 30)).id();
		context.getBean(com.galactique.gestionecole.schoolclasses.application.SchoolCatalogApplicationService.class)
			.createClassroom(school.id(), nextYear, school.classId(), "A", "A", 60, com.galactique.gestionecole.support.SchoolWorld.PLATFORM);
		enroll(school, nextYear, enrolled).andExpect(status().isCreated());
		view(school).andExpect(jsonPath("$.subscription.usage.activeStudents").value(2));
	}

	@Test
	void concurrentEnrollmentsCannotExceedTheLimitTogether() throws Exception {
		School school = world.school();
		quota(school, ",\"maxActiveStudents\":1");
		List<UUID> students = List.of(unenrolled(school), unenrolled(school), unenrolled(school));
		try (var pool = Executors.newFixedThreadPool(3)) {
			var tasks = students.stream().<Callable<Integer>>map(id -> () -> enroll(school, school.yearId(), id).andReturn().getResponse().getStatus()).toList();
			long created = 0;
			for (var result : pool.invokeAll(tasks)) {
				created += result.get() == 201 ? 1 : 0;
			}
			assertEquals(1, created);
		}
		assertEquals(1, enrollments(school));
	}

	@Test
	void anImportLargerThanTheRemainingQuotaSavesNothing() throws Exception {
		School school = world.school();
		quota(school, ",\"maxActiveStudents\":2");
		String header = "nom_eleve;prenom_eleve;date_naissance;classe;nom_tuteur;prenom_tuteur;type_tuteur;email_tuteur\n";
		String rows = "Un;A;;Sixième;T;U;;\nDeux;B;;Sixième;T;U;;\n";
		importFile(school, header + rows + "Trois;C;;Sixième;T;U;;\n", "FAILED").andExpect(jsonPath("$.failureCode").value("QUOTA_EXCEEDED"));
		assertEquals(0, enrollments(school));
		assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM students WHERE establishment_id = ?", Integer.class, school.id()));
		importFile(school, header + rows, "COMPLETED");
		assertEquals(2, enrollments(school));
	}

	@Test
	void staffCreationReactivationAndSchoolReopeningRespectTheLimit() throws Exception {
		School school = world.school();
		Person first = world.employee(school);
		Person second = world.employee(school);
		String subscription = quota(school, ",\"maxStaff\":2");
		String position = jdbc.queryForObject("SELECT position_id FROM employees WHERE id = ?", UUID.class, first.id()).toString();
		invite(school, position).andExpect(status().isConflict()).andExpect(jsonPath("$.resource").value("STAFF"));
		world.send(delete(school.url() + "/employees/" + second.id()), ADMIN, null, "can_employee_delete").andExpect(status().isNoContent());
		invite(school, position).andExpect(status().isCreated());
		world.send(post(school.url() + "/employees/" + second.id() + "/reactivation"), ADMIN, null, "can_employee_delete").andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value(EXCEEDED));

		world.send(delete(school.url()), ADMIN, null, "can_establishment_delete").andExpect(status().isNoContent());
		jdbc.update("UPDATE saas_subscriptions SET max_staff = 1 WHERE id = ?", UUID.fromString(subscription));
		reopen(school).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(EXCEEDED));
		assertEquals(false, jdbc.queryForObject("SELECT enabled FROM establishments WHERE id = ?", Boolean.class, school.id()));
		assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM employees WHERE establishment_id = ? AND enabled = TRUE", Integer.class, school.id()));
		jdbc.update("UPDATE saas_subscriptions SET max_staff = 2 WHERE id = ?", UUID.fromString(subscription));
		reopen(school).andExpect(status().isOk());
		assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM employees WHERE establishment_id = ? AND enabled = TRUE", Integer.class, school.id()));
	}

	@Test
	void campusesStopAtTheLimitAndAnArchivedCampusFreesItsPlace() throws Exception {
		School school = world.school();
		var licenses = context.getBean(LicenseApplicationService.class);
		quota(school, ",\"maxCampuses\":1");
		var offer = licenses.createOffer("MC-" + UUID.randomUUID().toString().substring(0, 8), "Multi-campus", EnumSet.allOf(LicenseFeature.class));
		licenses.assign(school.id(), offer.id(), null, null, "TEST_FIXTURE");
		String first = JsonPath.read(campus(school, "A").andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
		campus(school, "B").andExpect(status().isConflict()).andExpect(jsonPath("$.resource").value("CAMPUSES"));
		world.send(delete(school.url() + "/campuses/" + first), ADMIN, null, "can_campus_delete").andExpect(status().isNoContent());
		campus(school, "B").andExpect(status().isCreated());
	}

	@Test
	void theOperatorChangesTheLimitsOfARunningSubscription() throws Exception {
		School school = world.school();
		String id = quota(school, ",\"maxCampuses\":1");
		var licenses = context.getBean(LicenseApplicationService.class);
		var offer = licenses.createOffer("MC-" + UUID.randomUUID().toString().substring(0, 8), "Multi-campus", EnumSet.allOf(LicenseFeature.class));
		licenses.assign(school.id(), offer.id(), null, null, "TEST_FIXTURE");
		campus(school, "A").andExpect(status().isCreated());
		campus(school, "B").andExpect(status().isConflict());
		quotas(id, "{\"maxCampuses\":-1}", PLATFORM).andExpect(status().isBadRequest());
		quotas(id, "{}", "can_subscription_read_all").andExpect(status().isForbidden());
		quotas(id, "{\"maxCampuses\":2,\"maxStaff\":7}", PLATFORM).andExpect(status().isOk())
			.andExpect(jsonPath("$.maxCampuses").value(2)).andExpect(jsonPath("$.maxStaff").value(7));
		campus(school, "B").andExpect(status().isCreated());
		// Sous l'usage : rien n'est retiré, seuls les ajouts sont refusés.
		quotas(id, "{\"maxCampuses\":0}", PLATFORM).andExpect(status().isOk()).andExpect(jsonPath("$.usage.campuses").value(2));
		campus(school, "C").andExpect(status().isConflict());
		quotas(id, "{}", PLATFORM).andExpect(status().isOk());
		campus(school, "C").andExpect(status().isCreated());
		world.send(get("/api/v1/admin/subscriptions/" + id + "/events"), ADMIN, null, PLATFORM)
			.andExpect(jsonPath("$[?(@.action == 'QUOTAS_UPDATED')]").isNotEmpty());
		admin("/subscriptions/" + id + "/cancel", reason()).andExpect(status().isOk());
		quotas(id, "{}", PLATFORM).andExpect(status().isConflict());
	}

	private org.springframework.test.web.servlet.ResultActions quotas(String subscription, String json, String... permissions) throws Exception {
		return world.send(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(
			"/api/v1/admin/subscriptions/" + subscription + "/quotas"), ADMIN, json, permissions);
	}

	private String quota(School school, String quotas) throws Exception {
		return subscribe(school, clock.today().plusDays(30), quotas);
	}

	private UUID unenrolled(School school) {
		return context.getBean(StudentRepository.class).save(school.id(), "Eleve", UUID.randomUUID().toString().substring(0, 8)).id();
	}

	private org.springframework.test.web.servlet.ResultActions enroll(School school, UUID year, UUID student) throws Exception {
		return world.send(post(school.url() + "/school-years/" + year + "/enrollments"), ADMIN,
			"{\"studentId\":\"" + student + "\",\"schoolClassId\":\"" + school.classId() + "\"}", "can_enrollment_create");
	}

	private org.springframework.test.web.servlet.ResultActions importFile(School school, String csv, String expected) throws Exception {
		String url = school.yearUrl() + "/student-imports";
		var request = multipart(url).file(new MockMultipartFile("file", "eleves.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8)));
		var caller = org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user(ADMIN).authorities(
			java.util.stream.Stream.of("can_student_import", "can_student_create", "can_enrollment_create", "can_guardian_link")
				.map(org.springframework.security.core.authority.SimpleGrantedAuthority::new).toList());
		String id = JsonPath.read(context.getBean(org.springframework.test.web.servlet.MockMvc.class).perform(request.with(caller)).andExpect(status().isAccepted())
			.andReturn().getResponse().getContentAsString(), "$.id");
		for (int attempt = 0; attempt < 300; attempt++) {
			var result = world.send(get(url + "/" + id), ADMIN, null, "can_student_import");
			if (List.of("COMPLETED", "FAILED").contains(JsonPath.<String>read(result.andReturn().getResponse().getContentAsString(), "$.status"))) {
				return result.andExpect(jsonPath("$.status").value(expected));
			}
			Thread.sleep(100);
		}
		throw new AssertionError("The import did not finish");
	}

	private org.springframework.test.web.servlet.ResultActions invite(School school, String position) throws Exception {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		return world.send(post(school.url() + "/employees"), ADMIN, "{\"employeeNumber\":\"" + suffix + "\",\"firstName\":\"A\",\"lastName\":\"B\",\"email\":\""
			+ suffix + "@example.org\",\"positionId\":\"" + position + "\"}", "can_employee_create");
	}

	private org.springframework.test.web.servlet.ResultActions reopen(School school) throws Exception {
		return world.send(post(school.url() + "/reactivation"), ADMIN, null, "can_establishment_delete");
	}

	private org.springframework.test.web.servlet.ResultActions campus(School school, String code) throws Exception {
		return world.send(post(school.url() + "/campuses"), ADMIN, "{\"code\":\"" + code + "\",\"name\":\"" + code + "\"}", "can_campus_create");
	}

	private int enrollments(School school) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM enrollments WHERE establishment_id = ?", Integer.class, school.id());
	}
}
