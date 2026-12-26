package com.galactique.gestionecole.communication.api;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import com.galactique.gestionecole.security.domain.SecurityAccountProvisioner;
import com.galactique.gestionecole.support.SchoolWorld;
import com.galactique.gestionecole.support.SchoolWorld.Person;
import com.galactique.gestionecole.support.SchoolWorld.School;
import com.jayway.jsonpath.JsonPath;

@SpringBootTest(properties = "management.health.mail.enabled=false")
@AutoConfigureMockMvc
@ActiveProfiles("local")
class AnnouncementControllerTests {
	private static final String ADMIN = "admin-tech";
	private static final String SELF = "can_communication_read_self";

	@Autowired ApplicationContext context;
	@Autowired JdbcTemplate jdbc;
	private SchoolWorld world;

	@BeforeEach
	void setUp() {
		world = new SchoolWorld(context);
	}

	@Test
	void aDraftIsInvisibleUntilPublishedThenDisappearsOnceArchivedOrExpired() throws Exception {
		School school = world.school();
		Person employee = world.employee(school);
		String id = create(school, "{\"title\":\" Réunion \",\"body\":\"Lundi\",\"audience\":\"STAFF\"}");
		inbox(employee).andExpect(jsonPath("$.content", hasSize(0)));
		world.send(patch(url(school) + "/" + id), ADMIN, "{\"title\":\"Réunion du personnel\"}", "can_announcement_update")
			.andExpect(status().isOk()).andExpect(jsonPath("$.body").value("Lundi")).andExpect(jsonPath("$.status").value("DRAFT"));
		act(school, id, "publish").andExpect(status().isOk()).andExpect(jsonPath("$.recipientCount").value(1))
			.andExpect(jsonPath("$.readCount").value(0));
		world.send(patch(url(school) + "/" + id), ADMIN, "{\"title\":\"Trop tard\"}", "can_announcement_update")
			.andExpect(status().isConflict());
		act(school, id, "publish").andExpect(status().isConflict());

		inbox(employee).andExpect(jsonPath("$.content[0].title").value("Réunion du personnel")).andExpect(jsonPath("$.content[0].read").value(false));
		summary(employee).andExpect(jsonPath("$.unreadAnnouncements").value(1));
		for (int attempt = 0; attempt < 2; attempt++) {
			world.send(post("/api/v1/me/announcements/" + id + "/read"), employee.email(), null, SELF).andExpect(status().isNoContent());
		}
		summary(employee).andExpect(jsonPath("$.unreadAnnouncements").value(0));
		world.send(get("/api/v1/me/announcements?unreadOnly=true"), employee.email(), null, SELF).andExpect(jsonPath("$.content", hasSize(0)));
		world.send(get(url(school) + "?status=PUBLISHED"), ADMIN, null, "can_announcement_read").andExpect(jsonPath("$.content[0].readCount").value(1));

		String expiring = create(school, "{\"title\":\"Expire\",\"body\":\"x\",\"audience\":\"ALL\",\"expiresAt\":\"2099-01-01T00:00:00Z\"}");
		act(school, expiring, "publish").andExpect(status().isOk());
		inbox(employee).andExpect(jsonPath("$.content", hasSize(2)));
		jdbc.update("UPDATE announcements SET published_at = TIMESTAMP WITH TIME ZONE '2020-01-01 00:00:00+00', "
			+ "expires_at = TIMESTAMP WITH TIME ZONE '2020-01-02 00:00:00+00' WHERE id = ?", UUID.fromString(expiring));
		act(school, id, "archive").andExpect(status().isOk());
		inbox(employee).andExpect(jsonPath("$.content", hasSize(0)));
		world.send(post("/api/v1/me/announcements/" + expiring + "/read"), employee.email(), null, SELF).andExpect(status().isNotFound());
	}

	@Test
	void recipientsFollowTheAudienceTheClassesAndTheGuardianLinks() throws Exception {
		School school = world.school();
		UUID otherClass = world.schoolClass(school, "5");
		UUID child = world.student(school);
		Person targeted = world.guardian(child, world.student(school));
		UUID otherChild = context.getBean(com.galactique.gestionecole.students.domain.StudentRepository.class).save(school.id(), "Autre", "Classe").id();
		world.enroll(school, otherChild, otherClass);
		Person otherParent = world.guardian(otherChild);
		Person employee = world.employee(school);
		Person outsider = world.employee(world.school());

		String id = create(school, "{\"title\":\"Sortie\",\"body\":\"x\",\"audience\":\"GUARDIANS\",\"academicYearId\":\"" + school.yearId()
			+ "\",\"schoolClassIds\":[\"" + school.classId() + "\"]}");
		act(school, id, "publish").andExpect(jsonPath("$.recipientCount").value(1));
		inbox(targeted).andExpect(jsonPath("$.content", hasSize(1)));
		for (Person person : new Person[] {otherParent, employee, outsider}) {
			inbox(person).andExpect(jsonPath("$.content", hasSize(0)));
			world.send(post("/api/v1/me/announcements/" + id + "/read"), person.email(), null, SELF).andExpect(status().isNotFound());
		}
		jdbc.update("DELETE FROM guardian_student_links WHERE guardian_id = ?", targeted.id());
		inbox(targeted).andExpect(jsonPath("$.content", hasSize(0)));
	}

	@Test
	void anEmployeeWhoIsAlsoAParentReceivesAnAnnouncementOnce() throws Exception {
		School school = world.school();
		String email = "both-" + UUID.randomUUID() + "@example.org";
		UUID account = context.getBean(SecurityAccountProvisioner.class).createEmployeeAccount(email, "test-password-21", Set.of("STAFF"));
		Person both = world.employee(school, email, account);
		world.guardian(email, account, world.student(school), world.student(school));
		String id = create(school, "{\"title\":\"Pour tous\",\"body\":\"x\",\"audience\":\"ALL\"}");
		act(school, id, "publish").andExpect(jsonPath("$.recipientCount").value(1));
		inbox(both).andExpect(jsonPath("$.content", hasSize(1))).andExpect(jsonPath("$.totalElements").value(1));
		summary(both).andExpect(jsonPath("$.unreadAnnouncements").value(1));
	}

	@Test
	void invalidRequestsMissingPermissionsAndOtherSchoolsAreRefused() throws Exception {
		School school = world.school();
		School other = world.school();
		Person employee = world.employee(school);
		for (String body : new String[] {"{\"title\":\" \",\"body\":\"x\",\"audience\":\"ALL\"}",
			"{\"title\":\"" + "a".repeat(161) + "\",\"body\":\"x\",\"audience\":\"ALL\"}", "{\"title\":\"a\",\"audience\":\"ALL\"}",
			"{\"title\":\"a\",\"body\":\"x\",\"audience\":\"NOBODY\"}",
			"{\"title\":\"a\",\"body\":\"x\",\"audience\":\"GUARDIANS\",\"schoolClassIds\":[\"" + school.classId() + "\"]}",
			"{\"title\":\"a\",\"body\":\"x\",\"audience\":\"ALL\",\"academicYearId\":\"" + school.yearId() + "\",\"schoolClassIds\":[\"" + school.classId() + "\"]}"}) {
			world.send(post(url(school)), ADMIN, body, "can_announcement_create").andExpect(status().isBadRequest());
		}
		String valid = "{\"title\":\"a\",\"body\":\"x\",\"audience\":\"ALL\"}";
		world.send(post(url(school)), ADMIN, valid, "can_announcement_read").andExpect(status().isForbidden());
		world.send(post(url(other)), employee.email(), valid, "can_announcement_create").andExpect(status().isForbidden());
		world.send(get(url(other)), employee.email(), null, "can_announcement_read").andExpect(status().isForbidden());
		String foreign = create(other, valid);
		act(school, foreign, "publish").andExpect(status().isNotFound());
	}

	private String create(School school, String json) throws Exception {
		return JsonPath.read(world.send(post(url(school)), ADMIN, json, "can_announcement_create").andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString(), "$.id");
	}

	private org.springframework.test.web.servlet.ResultActions act(School school, String id, String action) throws Exception {
		return world.send(post(url(school) + "/" + id + "/" + action), ADMIN, null, "can_announcement_" + action);
	}

	private org.springframework.test.web.servlet.ResultActions inbox(Person person) throws Exception {
		return world.send(get("/api/v1/me/announcements"), person.email(), null, SELF).andExpect(status().isOk());
	}

	private org.springframework.test.web.servlet.ResultActions summary(Person person) throws Exception {
		return world.send(get("/api/v1/me/communication-summary"), person.email(), null, SELF).andExpect(status().isOk());
	}

	private static String url(School school) {
		return school.url() + "/announcements";
	}
}
