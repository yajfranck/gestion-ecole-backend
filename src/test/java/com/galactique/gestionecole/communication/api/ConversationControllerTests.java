package com.galactique.gestionecole.communication.api;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.galactique.gestionecole.support.SchoolWorld;
import com.galactique.gestionecole.support.SchoolWorld.Person;
import com.galactique.gestionecole.support.SchoolWorld.School;
import com.jayway.jsonpath.JsonPath;

@SpringBootTest(properties = "management.health.mail.enabled=false")
@AutoConfigureMockMvc
@ActiveProfiles("local")
@ExtendWith(OutputCaptureExtension.class)
class ConversationControllerTests {
	private static final String MINE = "/api/v1/guardians/me/conversations";
	private static final String CHILDREN = "can_guardian_read_children";
	private static final String[] STAFF = {"can_conversation_read", "can_conversation_create", "can_conversation_reply", "can_conversation_close"};

	@Autowired ApplicationContext context;
	@Autowired JdbcTemplate jdbc;
	private SchoolWorld world;

	@BeforeEach
	void setUp() {
		world = new SchoolWorld(context);
	}

	@Test
	void aGuardianAndTheSchoolShareAConversationUntilItIsClosed(CapturedOutput output) throws Exception {
		School school = world.school();
		UUID child = world.student(school);
		Person parent = world.guardian(child);
		Person first = world.employee(school);
		Person second = world.employee(school);
		String id = id(guardian(post(MINE), parent, guardianRequest(school, child, "Secret-question")).andExpect(status().isCreated())
			.andExpect(jsonPath("$.kind").value("SCHOOL_GUARDIAN")).andExpect(jsonPath("$.unreadCount").value(0)));

		for (Person member : new Person[] {first, second}) {
			staff(get(url(school)), member, null).andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(1)))
				.andExpect(jsonPath("$.content[0].unreadCount").value(1)).andExpect(jsonPath("$.content[0].guardianName").value("Paul Parent"));
		}
		staff(post(url(school) + "/" + id + "/read"), first, null).andExpect(status().isNoContent());
		staff(get(url(school)), first, null).andExpect(jsonPath("$.content[0].unreadCount").value(0));
		staff(get(url(school)), second, null).andExpect(jsonPath("$.content[0].unreadCount").value(1));

		staff(post(url(school) + "/" + id + "/messages"), first, "{\"body\":\"Secret-answer\"}").andExpect(status().isCreated())
			.andExpect(jsonPath("$.mine").value(true)).andExpect(jsonPath("$.fromSchool").value(true));
		world.send(get("/api/v1/me/communication-summary"), parent.email(), null, "can_communication_read_self").andExpect(jsonPath("$.unreadMessages").value(1));
		guardian(get(MINE + "/" + id + "/messages"), parent, null).andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(2)))
			.andExpect(jsonPath("$.content[0].body").value("Secret-answer")).andExpect(jsonPath("$.content[0].mine").value(false));
		guardian(post(MINE + "/" + id + "/read"), parent, null).andExpect(status().isNoContent());
		world.send(get("/api/v1/me/communication-summary"), parent.email(), null, "can_communication_read_self").andExpect(jsonPath("$.unreadMessages").value(0));

		guardian(post(MINE + "/" + id + "/messages"), parent, "{\"body\":\"" + "a".repeat(4001) + "\"}").andExpect(status().isBadRequest());
		guardian(post(MINE + "/" + id + "/messages"), parent, "{\"body\":\"Secret-broken").andExpect(status().isBadRequest());
		staff(post(url(school) + "/" + id + "/close"), first, null).andExpect(status().isOk()).andExpect(jsonPath("$.closed").value(true));
		guardian(post(MINE + "/" + id + "/messages"), parent, "{\"body\":\"x\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONVERSATION_CLOSED"));
		staff(post(url(school) + "/" + id + "/messages"), first, "{\"body\":\"x\"}").andExpect(status().isConflict());
		assertFalse(output.getAll().contains("Secret-"));
	}

	@Test
	void aMessageSentAgainAfterATimeoutIsNotDuplicated() throws Exception {
		School school = world.school();
		UUID child = world.student(school);
		Person parent = world.guardian(child);
		Person member = world.employee(school);
		String first = ",\"clientMessageId\":\"" + UUID.randomUUID() + "\"}";
		String start = guardianRequest(school, child, "Bonjour").replaceAll("}$", java.util.regex.Matcher.quoteReplacement(first));
		String id = id(guardian(post(MINE), parent, start).andExpect(status().isCreated()));
		guardian(post(MINE), parent, start).andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(id));
		guardian(get(MINE), parent, null).andExpect(jsonPath("$.content", hasSize(1)));

		for (boolean staff : new boolean[] {false, true}) {
			String messages = (staff ? url(school) : MINE) + "/" + id + "/messages";
			String key = ",\"clientMessageId\":\"" + UUID.randomUUID() + "\"}";
			String sent = id(send(staff, post(messages), staff ? member : parent, "{\"body\":\"Oui\"" + key).andExpect(status().isCreated()));
			send(staff, post(messages), staff ? member : parent, "{\"body\":\"Oui\"" + key).andExpect(status().isCreated())
				.andExpect(jsonPath("$.id").value(sent));
			send(staff, post(messages), staff ? member : parent, "{\"body\":\"Non\"" + key).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("CLIENT_MESSAGE_ID_REUSED"));
			// Le même identifiant choisi par un autre compte reste un nouveau message.
			send(!staff, post((staff ? MINE : url(school)) + "/" + id + "/messages"), staff ? parent : member, "{\"body\":\"Non\"" + key)
				.andExpect(status().isCreated());
		}
		guardian(get(MINE + "/" + id + "/messages"), parent, null).andExpect(jsonPath("$.totalElements").value(5));
		guardian(post(MINE + "/" + id + "/messages"), parent, "{\"body\":\"x\",\"clientMessageId\":\"abc\"}").andExpect(status().isBadRequest());

		String internal = "{\"kind\":\"INTERNAL\",\"subject\":\"Conseil\",\"body\":\"x\",\"employeeIds\":[\"" + world.employee(school).id() + "\"]"
			+ ",\"clientMessageId\":\"" + UUID.randomUUID() + "\"}";
		String opened = id(staff(post(url(school)), member, internal).andExpect(status().isCreated()));
		staff(post(url(school)), member, internal).andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(opened));
		staff(post(url(school)), member, internal.replace("Conseil", "Autre")).andExpect(status().isConflict());
	}

	private ResultActions send(boolean staff, MockHttpServletRequestBuilder request, Person person, String json) throws Exception {
		return staff ? staff(request, person, json) : guardian(request, person, json);
	}

	@Test
	void anUnlinkedGuardianAndAnotherSchoolNeverReachAConversation() throws Exception {
		School school = world.school();
		School otherSchool = world.school();
		UUID child = world.student(school);
		Person parent = world.guardian(child);
		Person stranger = world.guardian(world.student(school));
		Person outsider = world.employee(otherSchool);
		String id = id(guardian(post(MINE), parent, guardianRequest(school, child, "x")).andExpect(status().isCreated()));

		guardian(post(MINE), stranger, guardianRequest(school, child, "x")).andExpect(status().isNotFound());
		guardian(post(MINE), parent, guardianRequest(otherSchool, child, "x")).andExpect(status().isNotFound());
		guardian(get(MINE), stranger, null).andExpect(jsonPath("$.content", hasSize(0)));
		guardian(get(MINE + "/" + id + "/messages"), stranger, null).andExpect(status().isNotFound());
		guardian(post(MINE + "/" + id + "/messages"), stranger, "{\"body\":\"x\"}").andExpect(status().isNotFound());
		guardian(post(MINE + "/" + id + "/read"), stranger, null).andExpect(status().isNotFound());
		staff(get(url(school) + "/" + id + "/messages"), outsider, null).andExpect(status().isForbidden());
		staff(get(url(otherSchool) + "/" + id + "/messages"), outsider, null).andExpect(status().isNotFound());
		staff(post(url(otherSchool) + "/" + id + "/messages"), outsider, "{\"body\":\"x\"}").andExpect(status().isNotFound());

		jdbc.update("DELETE FROM guardian_student_links WHERE guardian_id = ?", parent.id());
		guardian(get(MINE), parent, null).andExpect(jsonPath("$.content", hasSize(0)));
		guardian(get(MINE + "/" + id + "/messages"), parent, null).andExpect(status().isNotFound());
		guardian(post(MINE + "/" + id + "/messages"), parent, "{\"body\":\"x\"}").andExpect(status().isNotFound());
		world.send(get("/api/v1/me/communication-summary"), parent.email(), null, "can_communication_read_self").andExpect(jsonPath("$.unreadMessages").value(0));
	}

	@Test
	void anInternalConversationIsVisibleToItsParticipantsOnly() throws Exception {
		School school = world.school();
		Person author = world.employee(school);
		Person invited = world.employee(school);
		Person administrator = world.employee(school);
		String id = id(staff(post(url(school)), author, "{\"kind\":\"INTERNAL\",\"subject\":\"Conseil\",\"body\":\"x\",\"employeeIds\":[\""
			+ invited.id() + "\"]}").andExpect(status().isCreated()).andExpect(jsonPath("$.participantNames", hasSize(2))));
		staff(get(url(school) + "/" + id + "/messages"), invited, null).andExpect(status().isOk());

		staff(get(url(school)), administrator, null).andExpect(jsonPath("$.content", hasSize(0)));
		staff(get(url(school) + "/" + id + "/messages"), administrator, null).andExpect(status().isNotFound());
		staff(post(url(school) + "/" + id + "/messages"), administrator, "{\"body\":\"x\"}").andExpect(status().isNotFound());
		staff(post(url(school) + "/" + id + "/close"), administrator, null).andExpect(status().isNotFound());
		world.send(get(url(school) + "/" + id + "/messages"), "admin-tech", null, STAFF).andExpect(status().isForbidden());

		jdbc.update("UPDATE employees SET enabled = FALSE WHERE id = ?", invited.id());
		staff(get(url(school) + "/" + id + "/messages"), invited, null).andExpect(status().isForbidden());
	}

	@Test
	void recipientsAndCreationStayInsideTheSchool() throws Exception {
		School school = world.school();
		School other = world.school();
		Person author = world.employee(school);
		Person foreign = world.employee(other);
		UUID child = world.student(school);
		Person parent = world.guardian(child);
		staff(get(url(school) + "/recipients"), author, null).andExpect(status().isOk()).andExpect(jsonPath("$.employees[*].id", not(hasItem(foreign.id().toString()))))
			.andExpect(jsonPath("$.guardians", hasSize(1))).andExpect(jsonPath("$.guardians[0].studentId").value(child.toString()));
		staff(post(url(school)), author, "{\"kind\":\"INTERNAL\",\"subject\":\"a\",\"body\":\"x\",\"employeeIds\":[\"" + foreign.id() + "\"]}")
			.andExpect(status().isNotFound());
		staff(post(url(school)), author, "{\"kind\":\"SCHOOL_GUARDIAN\",\"subject\":\"a\",\"body\":\"x\",\"studentId\":\"" + world.student(school)
			+ "\",\"guardianId\":\"" + parent.id() + "\"}").andExpect(status().isNotFound());
		staff(post(url(school)), author, "{\"kind\":\"SCHOOL_GUARDIAN\",\"subject\":\"a\",\"body\":\"x\",\"studentId\":\"" + child
			+ "\",\"guardianId\":\"" + parent.id() + "\"}").andExpect(status().isCreated());
		guardian(get(MINE), parent, null).andExpect(jsonPath("$.content[0].unreadCount").value(1));
		world.send(post(url(school)), author.email(), "{}", "can_conversation_read").andExpect(status().isForbidden());
	}

	private ResultActions staff(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request, Person person, String json) throws Exception {
		return world.send(request, person.email(), json, STAFF);
	}

	private ResultActions guardian(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request, Person person, String json) throws Exception {
		return world.send(request, person.email(), json, CHILDREN);
	}

	private static String guardianRequest(School school, UUID child, String body) {
		return "{\"establishmentId\":\"" + school.id() + "\",\"studentId\":\"" + child + "\",\"subject\":\"Absence\",\"body\":\"" + body + "\"}";
	}

	private static String id(ResultActions result) throws Exception {
		return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
	}

	private static String url(School school) {
		return school.url() + "/conversations";
	}
}
