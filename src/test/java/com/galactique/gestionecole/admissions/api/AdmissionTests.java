package com.galactique.gestionecole.admissions.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.galactique.gestionecole.tuition.application.CreateTuitionFeeCommand;
import com.galactique.gestionecole.tuition.application.TuitionApplicationService;
import com.galactique.gestionecole.tuition.domain.DefaultTuitionFeeType;
import com.galactique.gestionecole.tuition.domain.PaymentPlanTerms;
import com.galactique.gestionecole.tuition.domain.PaymentScheduleRepository;
import com.galactique.gestionecole.tuition.domain.TuitionFeeTypeDraft;
import com.galactique.gestionecole.tuition.domain.TuitionRepository;
import com.galactique.gestionecole.security.application.AuthorizationResolver;
import com.galactique.gestionecole.security.infrastructure.jwt.JwtTokenService;
import com.galactique.gestionecole.support.SchoolWorld;
import com.galactique.gestionecole.support.SchoolWorld.School;
import com.jayway.jsonpath.JsonPath;
import com.galactique.gestionecole.support.MailMessages;
import jakarta.mail.internet.MimeMessage;

/** Du compte parent à l'accès à l'école, avec de vrais jetons : les droits viennent de la base. */
@SpringBootTest(properties = {"management.health.mail.enabled=false", "app.admissions.max-registrations-per-hour=1000",
	"spring.datasource.url=jdbc:h2:mem:admission_tests;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
@ActiveProfiles("local")
class AdmissionTests {
	private static final String REGISTER = "/api/v1/parent-registrations";
	private static final String SCHOOLS = "/api/v1/parent/admission-schools";
	private static final String REQUESTS = "/api/v1/parent/admission-requests";
	private static final String PASSWORD = "mot-de-passe-solide";
	private static final String ACCEPT = "{\"paymentRequired\":true}";
	private static final byte[] PDF = "%PDF-1.7 acte".getBytes(StandardCharsets.US_ASCII);

	@TempDir static Path storage;

	@DynamicPropertySource
	static void storage(DynamicPropertyRegistry registry) {
		registry.add("app.admissions.storage-root", () -> storage.toString());
	}

	@Autowired ApplicationContext context;
	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired JwtTokenService tokens;
	@Autowired AuthorizationResolver authorizations;
	@MockitoBean JavaMailSender mailSender;

	@org.junit.jupiter.api.BeforeEach
	void createRealMessages() { MailMessages.createRealMessages(mailSender); }
	SchoolWorld world;

	@BeforeEach
	void setUp() {
		world = new SchoolWorld(context);
	}

	@Test
	void aVerifiedAddressCreatesAnAccountWithoutAnySchool() throws Exception {
		String email = email();
		register(email).andExpect(status().isAccepted());
		assertEquals(0, accounts(email));
		String token = tokenFrom(lastMail());
		confirm(token, "court").andExpect(status().isBadRequest());
		confirm(token, PASSWORD).andExpect(status().isNoContent());
		confirm(token, PASSWORD).andExpect(status().isUnauthorized());
		assertEquals(1, accounts(email));
		mvc.perform(post("/api/v1/login").contentType(MediaType.APPLICATION_JSON)
			.content("{\"login\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}")).andExpect(status().isOk());
		assertTrue(authorizations.snapshot(email).establishmentPermissions().isEmpty());
		send(get("/api/v1/guardians/me/children"), email).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
	}

	@Test
	void registrationNeverRevealsKnownAddressesNorBypassesASchoolInvitation() throws Exception {
		School school = world.school();
		String known = world.employee(school).email();
		register(known).andExpect(status().isAccepted()).andExpect(content().string(""));
		assertFalse(MailMessages.text(lastMail()).contains("token="));

		String invited = email();
		world.bean(com.galactique.gestionecole.guardians.domain.GuardianRepository.class).save("Awa", "Invitée", invited);
		register(invited).andExpect(status().isAccepted()).andExpect(content().string(""));
		assertFalse(MailMessages.text(lastMail()).contains("token="));
		assertEquals(0, accounts(invited));
	}

	@Test
	void linksExpireAndRepeatedRequestsStopSendingMail() throws Exception {
		String email = email();
		register(email);
		String token = tokenFrom(lastMail());
		jdbc.update("UPDATE parent_registrations SET expires_at = ? WHERE email = ?", Timestamp.from(Instant.now().minusSeconds(1)), email);
		confirm(token, PASSWORD).andExpect(status().isUnauthorized());
		register(email); register(email);
		clearInvocations(mailSender);
		register(email).andExpect(status().isAccepted());
		verify(mailSender, never()).send(any(MimeMessage.class));
		mvc.perform(post(REGISTER).contentType(MediaType.APPLICATION_JSON).content("{\"firstName\":\"\",\"lastName\":\"B\",\"email\":\"x\"}"))
			.andExpect(status().isBadRequest());
	}

	@Test
	void theAccountPhoneIsRequiredAndProposedInRequests() throws Exception {
		for (String phone : new String[] {"null", "\" \"", "\"abcdefgh\"", "\"1234567\"", "\"1234567890123456\""}) {
			String email = email();
			register(email, phone).andExpect(status().isBadRequest());
			assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM parent_registrations WHERE email = ?", Integer.class, email));
		}
		School school = openSchool();
		String parent = parent();
		send(get(SCHOOLS + "/" + school.id()), parent).andExpect(status().isOk())
			.andExpect(jsonPath("$.guardianPhone").value("+237 611 22 33 44"));
		jdbc.update("UPDATE guardians SET phone = NULL WHERE email = ?", parent);
		send(get(SCHOOLS + "/" + school.id()), parent).andExpect(status().isOk())
			.andExpect(jsonPath("$.guardianPhone").value(org.hamcrest.Matchers.nullValue()));
	}

	@Test
	void onlySchoolsThatOpenedAdmissionsAreFound() throws Exception {
		School open = openSchool();
		School closed = world.school();
		String parent = parent();
		jdbc.update("DELETE FROM establishment_types WHERE establishment_id = ?", open.id());
		jdbc.update("INSERT INTO establishment_types (establishment_id, type) VALUES (?, 'LYCEE')", open.id());
		String city = "Zoétélé " + UUID.randomUUID().toString().substring(0, 6);
		jdbc.update("UPDATE establishments SET city = ? WHERE id IN (?, ?)", city, open.id(), closed.id());
		String search = city.replace("é", "e").toUpperCase();
		send(get(SCHOOLS).param("type", "LYCEE").param("search", search), parent).andExpect(status().isOk())
			.andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.content[0].id").value(open.id().toString()))
			.andExpect(jsonPath("$.content[0].types[0]").value("LYCEE"));
		send(get(SCHOOLS).param("type", "PRIMARY").param("search", search), parent).andExpect(jsonPath("$.totalElements").value(0));
		send(get(SCHOOLS + "/" + open.id()), parent).andExpect(status().isOk())
			.andExpect(jsonPath("$.file.documentTypes.length()").value(2));
		send(get(SCHOOLS + "/" + closed.id()), parent).andExpect(status().isNotFound());
		create(closed, parent).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SCHOOL_CLOSED"));
		send(get(SCHOOLS).param("size", "101"), parent).andExpect(status().isBadRequest());

		jdbc.update("INSERT INTO establishment_modules (establishment_id, module, enabled, updated_by, updated_at) VALUES (?, 'ADMISSIONS', FALSE, 'x', CURRENT_TIMESTAMP)", open.id());
		send(get(SCHOOLS).param("search", search), parent).andExpect(jsonPath("$.totalElements").value(0));
		send(get(open.url() + "/admissions"), staff(open)).andExpect(status().isForbidden());
	}

	@Test
	void theParentReachesTheSchoolOnlyAfterAcceptingTheInvitation() throws Exception {
		School school = openSchool();
		String parent = parent();
		String staff = staff(school);
		String request = submitted(school, parent);
		String url = school.url() + "/admissions/" + request;
		send(get(school.url() + "/admissions").param("status", "SUBMITTED").param("search", "zoe"), staff).andExpect(status().isOk())
			.andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.content[0].guardianEmail").value(parent));
		String document = JsonPath.read(body(send(get(url), staff)), "$.documents[0].id");
		send(get(url + "/documents/" + document), staff).andExpect(status().isOk()).andExpect(content().bytes(PDF))
			.andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, org.hamcrest.Matchers.startsWith("attachment")));

		send(post(REQUESTS + "/" + request + "/invitation/accept"), parent).andExpect(status().isConflict());
		send(post(url + "/accept"), staff, ACCEPT).andExpect(status().isOk()).andExpect(jsonPath("$.request.status").value("INVITED"))
			.andExpect(jsonPath("$.request.studentId").isNotEmpty());
		assertTrue(MailMessages.text(lastMail()).contains("/parent/admissions/" + request));
		// L'école a accepté, mais le parent n'a encore aucun accès.
		assertTrue(authorizations.snapshot(parent).establishmentPermissions().isEmpty());
		send(get("/api/v1/guardians/me/children"), parent).andExpect(jsonPath("$").isEmpty());
		send(post(url + "/accept"), staff, ACCEPT).andExpect(status().isConflict());
		send(post(url + "/invitation"), staff).andExpect(status().isNoContent());

		send(post(REQUESTS + "/" + request + "/invitation/accept"), parent()).andExpect(status().isNotFound());
		send(post(REQUESTS + "/" + request + "/invitation/accept"), parent).andExpect(status().isOk())
			.andExpect(jsonPath("$.request.status").value("JOINED"));
		assertTrue(authorizations.snapshot(parent).establishmentPermissions().containsKey(school.id()));
		send(get("/api/v1/guardians/me/children"), parent).andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].firstName").value("Zoé"));
		send(post(REQUESTS + "/" + request + "/invitation/accept"), parent).andExpect(status().isConflict());
	}

	@Test
	void theInvitationIsSentOnceTheFirstRequiredFeeIsPaid() throws Exception {
		School school = openSchool();
		String parent = parent();
		String staff = staff(school);
		UUID type = feeType(school, DefaultTuitionFeeType.PRE_REGISTRATION);
		UUID fee = fee(school, type, "Préinscription", "10000", school.classId());
		fee(school, feeType(school, DefaultTuitionFeeType.REGISTRATION), "Inscription", "50000", null);
		String request = submitted(school, parent);
		String url = school.url() + "/admissions/" + request;
		String accepted = body(send(post(url + "/accept"), staff, ACCEPT).andExpect(status().isOk())
			.andExpect(jsonPath("$.request.status").value("AWAITING_PAYMENT")).andExpect(jsonPath("$.requiredFees.length()").value(1))
			.andExpect(jsonPath("$.requiredFees[0].name").value("Préinscription")).andExpect(jsonPath("$.requiredFees[0].balance").value(10000))
			.andExpect(jsonPath("$.requiredFees[0].enrollmentRequired").value(false)));
		assertTrue(MailMessages.text(lastMail()).contains("Préinscription (Year) : 10 000 FCFA"));
		UUID student = UUID.fromString(JsonPath.read(accepted, "$.request.studentId"));

		send(get(REQUESTS + "/" + request), parent).andExpect(jsonPath("$.requiredFees[0].name").value("Préinscription"));
		send(post(REQUESTS + "/" + request + "/invitation/accept"), parent).andExpect(status().isConflict());
		send(post(REQUESTS + "/" + request + "/withdraw"), parent).andExpect(status().isConflict());
		create(school, parent).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DUPLICATE_REQUEST"));
		send(post(url + "/invitation"), staff).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FIRST_FEE_UNPAID"));
		assertPending(school, student, staff, true);
		send(get(school.url() + "/students/" + student + "/pending-admission"), staff(openSchool())).andExpect(status().isNotFound());

		pay(school, student, type, fee, "4000", staff).andExpect(status().isCreated());
		assertEquals("AWAITING_PAYMENT", statusOf(request));
		clearInvocations(mailSender);
		pay(school, student, type, fee, "6000", staff).andExpect(status().isCreated());
		verify(mailSender, timeout(5000)).send(any(MimeMessage.class));
		assertEquals("INVITED", statusOf(request));
		assertTrue(MailMessages.subject(lastMail()).contains("Invitation"));
		assertPending(school, student, staff, false);
		assertTrue(authorizations.snapshot(parent).establishmentPermissions().isEmpty());
		send(post(REQUESTS + "/" + request + "/invitation/accept"), parent).andExpect(status().isOk())
			.andExpect(jsonPath("$.request.status").value("JOINED")).andExpect(jsonPath("$.requiredFees").isEmpty());
	}

	@Test
	void theSchoolCanInviteWithoutWaitingForThePayment() throws Exception {
		School school = openSchool();
		String staff = staff(school);
		UUID type = feeType(school, DefaultTuitionFeeType.PRE_REGISTRATION);
		UUID fee = fee(school, type, "Préinscription", "10000", null);
		String parent = parent();
		String request = submitted(school, parent);
		String url = school.url() + "/admissions/" + request;
		// L'école voit le frais avant de décider ; le parent ne le voit pas encore.
		send(get(url), staff).andExpect(jsonPath("$.requiredFees[0].balance").value(10000));
		send(get(REQUESTS + "/" + request), parent).andExpect(jsonPath("$.requiredFees").isEmpty());
		send(post(url + "/accept"), staff, "{}").andExpect(status().isBadRequest());
		assertEquals("SUBMITTED", statusOf(request));
		clearInvocations(mailSender);
		UUID student = UUID.fromString(JsonPath.read(body(send(post(url + "/accept"), staff, "{\"paymentRequired\":false}")
			.andExpect(status().isOk()).andExpect(jsonPath("$.request.status").value("INVITED"))
			.andExpect(jsonPath("$.requiredFees[0].settled").value(false))), "$.request.studentId"));
		verify(mailSender).send(any(MimeMessage.class));
		assertTrue(MailMessages.subject(lastMail()).contains("Invitation"));
		send(get(REQUESTS + "/" + request), parent).andExpect(jsonPath("$.requiredFees").isEmpty());
		// Le frais reste dû : le reçu s'enregistre ensuite, sans nouvelle invitation.
		clearInvocations(mailSender);
		pay(school, student, type, fee, "10000", staff).andExpect(status().isCreated());
		verify(mailSender, never()).send(any(MimeMessage.class));
		send(get(url), staff).andExpect(jsonPath("$.requiredFees[0].settled").value(true));
	}

	@Test
	void theSchoolCanStopWaitingForThePayment() throws Exception {
		School school = openSchool();
		String staff = staff(school);
		fee(school, feeType(school, DefaultTuitionFeeType.PRE_REGISTRATION), "Préinscription", "10000", null);
		String request = submitted(school, parent());
		String url = school.url() + "/admissions/" + request;
		send(post(url + "/invitation?paymentRequired=false"), staff).andExpect(status().isConflict());
		send(post(url + "/accept"), staff, ACCEPT).andExpect(jsonPath("$.request.status").value("AWAITING_PAYMENT"));
		send(post(url + "/invitation"), staff).andExpect(status().isConflict());
		send(post(url + "/invitation?paymentRequired=false"), staff).andExpect(status().isNoContent());
		assertEquals("INVITED", statusOf(request));
		assertTrue(MailMessages.subject(lastMail()).contains("Invitation"));
	}

	@Test
	void aMailFailureNeverCancelsThePayment() throws Exception {
		School school = openSchool();
		String staff = staff(school);
		UUID type = feeType(school, DefaultTuitionFeeType.PRE_REGISTRATION);
		UUID fee = fee(school, type, "Préinscription", "10000", null);
		String request = submitted(school, parent());
		String url = school.url() + "/admissions/" + request;
		UUID student = UUID.fromString(JsonPath.read(body(send(post(url + "/accept"), staff, ACCEPT)), "$.request.studentId"));
		clearInvocations(mailSender);
		doThrow(new MailSendException("panne")).when(mailSender).send(any(MimeMessage.class));
		pay(school, student, type, fee, "10000", staff).andExpect(status().isCreated()).andExpect(jsonPath("$.balance").value(0));
		verify(mailSender, timeout(5000)).send(any(MimeMessage.class));
		awaitStatus(request, "AWAITING_PAYMENT");
		send(get(url), staff).andExpect(jsonPath("$.requiredFees[0].settled").value(true));
		doNothing().when(mailSender).send(any(MimeMessage.class));
		send(post(url + "/invitation"), staff).andExpect(status().isNoContent());
		assertEquals("INVITED", statusOf(request));
	}

	@Test
	void aRegistrationFeeIsCollectedOnceTheStudentIsEnrolledBeforeTheParentJoins() throws Exception {
		School school = openSchool();
		String staff = staff(school);
		UUID type = feeType(school, DefaultTuitionFeeType.REGISTRATION);
		UUID fee = fee(school, type, "Inscription", "50000", null);
		// Un frais d'une autre classe ne concerne pas l'enfant.
		fee(school, feeType(school, DefaultTuitionFeeType.PRE_REGISTRATION), "Préinscription", "1000", world.schoolClass(school, "OTHER"));
		String request = submitted(school, parent());
		String accepted = body(send(post(school.url() + "/admissions/" + request + "/accept"), staff, ACCEPT)
			.andExpect(jsonPath("$.request.status").value("AWAITING_PAYMENT")).andExpect(jsonPath("$.requiredFees[0].name").value("Inscription"))
			.andExpect(jsonPath("$.requiredFees[0].enrollmentRequired").value(true)));
		String student = JsonPath.read(accepted, "$.request.studentId");
		send(post(school.yearUrl() + "/enrollments"), staff, "{\"studentId\":\"" + student + "\",\"schoolClassId\":\"" + school.classId() + "\"}")
			.andExpect(status().isCreated());
		awaitStatus(request, "AWAITING_PAYMENT");
		pay(school, UUID.fromString(student), type, fee, "50000", staff).andExpect(status().isCreated()).andExpect(jsonPath("$.balance").value(0));
		awaitStatus(request, "INVITED");
	}

	@Test
	void theFirstInstallmentIsEnoughUnlessFullPaymentIsRequired() throws Exception {
		for (boolean full : new boolean[] {false, true}) {
			School school = openSchool();
			String staff = staff(school);
			UUID type = feeType(school, DefaultTuitionFeeType.PRE_REGISTRATION);
			UUID fee = fee(school, type, "Préinscription", "10000", null);
			jdbc.update("UPDATE establishments SET payment_order_enabled = ? WHERE id = ?", full, school.id());
			var terms = new PaymentPlanTerms(PaymentPlanTerms.Mode.INSTALLMENTS, PaymentPlanTerms.ChargeMode.ANNUAL, null, null, false, null, null,
				false, false, List.of(item("Tranche 1", LocalDate.now().plusMonths(1)), item("Tranche 2", LocalDate.now().plusMonths(2))),
				null, null, null, null, null, 0);
			UUID plan = UUID.randomUUID();
			world.bean(PaymentScheduleRepository.class).savePlan(new PaymentScheduleRepository.Plan(plan, school.id(), type, null, null, List.of(), List.of(),
				null, "Deux tranches", 1, null, true, true, terms, Instant.now(), "admin-tech"));
			String request = submitted(school, parent());
			UUID student = UUID.fromString(JsonPath.read(body(send(post(school.url() + "/admissions/" + request + "/accept"), staff, ACCEPT)), "$.request.studentId"));
			pay(school, student, type, fee, "5000", staff).andExpect(status().isCreated());
			awaitStatus(request, full ? "AWAITING_PAYMENT" : "INVITED");
			pay(school, student, type, fee, "5000", staff).andExpect(status().isCreated());
			awaitStatus(request, "INVITED");
		}
	}

	@Test
	void theSchoolCanAskForChangesThenReject() throws Exception {
		School school = openSchool();
		String parent = parent();
		String staff = staff(school);
		String request = submitted(school, parent);
		String url = school.url() + "/admissions/" + request;
		send(put(REQUESTS + "/" + request), parent, details(school, "Zoé")).andExpect(status().isConflict());
		send(post(url + "/request-changes"), staff, "{\"message\":\" \"}").andExpect(status().isBadRequest());
		send(post(url + "/request-changes"), staff, "{\"message\":\"Acte illisible\"}").andExpect(status().isOk());
		assertTrue(MailMessages.text(lastMail()).contains("Acte illisible"));
		send(get(REQUESTS + "/" + request), parent).andExpect(jsonPath("$.request.schoolMessage").value("Acte illisible"));
		send(put(REQUESTS + "/" + request), parent, details(school, "Zoé-Anne")).andExpect(status().isOk());
		send(post(REQUESTS + "/" + request + "/submit"), parent).andExpect(status().isOk())
			.andExpect(jsonPath("$.request.schoolMessage").isEmpty());
		send(post(url + "/reject"), staff, "{\"message\":\"Classe complète\"}").andExpect(status().isOk())
			.andExpect(jsonPath("$.request.status").value("REJECTED"));
		assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM students WHERE establishment_id = ?", Integer.class, school.id()));
		// Une demande refusée n'empêche pas d'en refaire une.
		create(school, parent).andExpect(status().isCreated());
	}

	@Test
	void requiredDocumentsAndFileContentAreChecked() throws Exception {
		School school = openSchool();
		String parent = parent();
		String request = JsonPath.read(body(create(school, parent).andExpect(status().isCreated())), "$.request.id");
		create(school, parent).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DUPLICATE_REQUEST"));
		send(get(school.url() + "/admissions/" + request), staff(school)).andExpect(status().isNotFound());
		send(post(REQUESTS + "/" + request + "/submit"), parent).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("DOCUMENTS_MISSING"));
		String type = requiredType(school);
		upload(request, type, "acte.pdf", "application/pdf", "<script>".getBytes(), parent).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_DOCUMENT"));
		upload(request, type, "acte.html", "text/html", "<p>".getBytes(), parent).andExpect(status().isBadRequest());
		upload(request, requiredType(openSchool()), "acte.pdf", "application/pdf", PDF, parent).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("DOCUMENT_TYPE_UNKNOWN"));
		long before = files();
		String document = JsonPath.read(body(upload(request, type, "acte.pdf", "application/pdf", PDF, parent).andExpect(status().isCreated())), "$.id");
		assertEquals(before + 1, files());
		String other = parent();
		send(get(REQUESTS + "/" + request), other).andExpect(status().isNotFound());
		send(get(REQUESTS + "/" + request + "/documents/" + document), other).andExpect(status().isNotFound());
		send(delete(REQUESTS + "/" + request + "/documents/" + document), other).andExpect(status().isNotFound());
		send(delete(REQUESTS + "/" + request + "/documents/" + document), parent).andExpect(status().isNoContent());
		assertEquals(before, files());
	}

	@Test
	void withdrawingDeletesTheFilesAndHidesTheRequest() throws Exception {
		School school = openSchool();
		String parent = parent();
		long before = files();
		String request = submitted(school, parent);
		assertEquals(before + 1, files());
		send(post(REQUESTS + "/" + request + "/withdraw"), parent).andExpect(status().isNoContent());
		assertEquals(before, files());
		send(get(school.url() + "/admissions/" + request), staff(school)).andExpect(status().isNotFound());
		send(get(REQUESTS), parent).andExpect(jsonPath("$.content[0].status").value("WITHDRAWN"));
	}

	@Test
	void aFailedInvitationMailChangesNothing() throws Exception {
		School school = openSchool();
		String request = submitted(school, parent());
		doThrow(new MailSendException("panne")).when(mailSender).send(any(MimeMessage.class));
		send(post(school.url() + "/admissions/" + request + "/accept"), staff(school), ACCEPT).andExpect(status().isServiceUnavailable());
		doNothing().when(mailSender).send(any(MimeMessage.class));
		assertEquals("SUBMITTED", jdbc.queryForObject("SELECT status FROM admission_requests WHERE id = ?", String.class, UUID.fromString(request)));
		assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM students WHERE establishment_id = ?", Integer.class, school.id()));
	}

	@Test
	void aFailedDecisionMailPutsTheRequestBackToReview() throws Exception {
		School school = openSchool();
		String staff = staff(school);
		String request = submitted(school, parent());
		String url = school.url() + "/admissions/" + request;
		doThrow(new MailSendException("panne")).when(mailSender).send(any(MimeMessage.class));
		send(post(url + "/reject"), staff, "{\"message\":\"Complet\"}").andExpect(status().isServiceUnavailable());
		assertEquals("SUBMITTED", statusOf(request));
		send(post(url + "/request-changes"), staff, "{\"message\":\"Acte\"}").andExpect(status().isServiceUnavailable());
		assertEquals("SUBMITTED", statusOf(request));
		doNothing().when(mailSender).send(any(MimeMessage.class));
		send(post(url + "/reject"), staff, "{\"message\":\"Complet\"}").andExpect(status().isOk());
		assertEquals("REJECTED", statusOf(request));
	}

	@Test
	void aRegistrationWhoseMailFailsLeavesNoTrace() throws Exception {
		String email = email();
		doThrow(new MailSendException("panne")).when(mailSender).send(any(MimeMessage.class));
		register(email).andExpect(status().isServiceUnavailable());
		assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM parent_registrations WHERE email = ?", Integer.class, email));
	}

	@Test
	void theDocumentsOfAnAccountShareOneStorageLimit() throws Exception {
		School school = openSchool();
		String parent = parent();
		String request = submitted(school, parent);
		String other = parent();
		String otherRequest = submitted(school, other);
		send(post(school.url() + "/admissions/" + request + "/request-changes"), staff(school), "{\"message\":\"Acte\"}").andExpect(status().isOk());
		send(post(school.url() + "/admissions/" + otherRequest + "/request-changes"), staff(school), "{\"message\":\"Acte\"}").andExpect(status().isOk());
		String type = jdbc.queryForObject("SELECT CAST(document_type_id AS VARCHAR) FROM admission_documents WHERE request_id = ?",
			String.class, UUID.fromString(request));
		jdbc.update("UPDATE admission_documents SET file_size = 209715200 - ? WHERE request_id = ?", PDF.length, UUID.fromString(request));
		upload(request, type, "a.pdf", "application/pdf", PDF, parent).andExpect(status().isCreated());
		long before = files();
		upload(request, type, "b.pdf", "application/pdf", PDF, parent).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("STORAGE_LIMIT"));
		assertEquals(before, files());
		upload(otherRequest, type, "b.pdf", "application/pdf", PDF, other).andExpect(status().isCreated());
	}

	@Test
	void schoolsAreIsolatedAndTheFileKeepsRemovedDocuments() throws Exception {
		School school = openSchool();
		School other = openSchool();
		String parent = parent();
		String request = submitted(school, parent);
		send(get(school.url() + "/admissions/" + request), staff(other)).andExpect(status().isNotFound());
		send(get(other.url() + "/admissions/" + request), staff(other)).andExpect(status().isNotFound());
		send(post(other.url() + "/admissions/" + request + "/accept"), staff(other), ACCEPT).andExpect(status().isNotFound());
		send(get(school.url() + "/admissions"), parent).andExpect(status().isForbidden());
		send(put(school.url() + "/admission-settings"), world.employee(school).email(), settings(false)).andExpect(status().isForbidden());

		String staff = staff(school);
		String foreign = "{\"open\":true,\"documentTypes\":[{\"id\":\"" + requiredType(other) + "\",\"label\":\"X\",\"required\":true}]}";
		send(put(school.url() + "/admission-settings"), staff, foreign).andExpect(status().isBadRequest());
		send(put(school.url() + "/admission-settings"), staff, "{\"open\":true,\"documentTypes\":[]}").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("FILE_REQUIRED"));
		send(put(school.url() + "/admission-settings"), staff, "{\"open\":true,\"documentTypes\":[{\"label\":\"Photo\",\"required\":false}]}")
			.andExpect(status().isOk()).andExpect(jsonPath("$.documentTypes.length()").value(1));
		send(get(school.url() + "/admissions/" + request), staff).andExpect(jsonPath("$.documents[0].label").value("Acte de naissance"));
	}

	@Test
	void theParentChoosesAClassOfTheSchool() throws Exception {
		School school = openSchool();
		School other = openSchool();
		String parent = parent();
		String name = jdbc.queryForObject("SELECT name FROM school_classes WHERE id = ?", String.class, school.classId());
		send(get(SCHOOLS + "/" + school.id()), parent).andExpect(jsonPath("$.classes.length()").value(1))
			.andExpect(jsonPath("$.classes[0].id").value(school.classId().toString())).andExpect(jsonPath("$.classes[0].name").value(name));
		send(post(REQUESTS), parent, "{\"establishmentId\":\"" + school.id() + "\",\"details\":" + details(other, "Zoé") + "}")
			.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CLASS_UNAVAILABLE"));
		String request = JsonPath.read(body(create(school, parent).andExpect(status().isCreated())
			.andExpect(jsonPath("$.request.requestedLevel").value(name))
			.andExpect(jsonPath("$.request.requestedClassId").value(school.classId().toString()))), "$.request.id");
		upload(request, requiredType(school), "acte.pdf", "application/pdf", PDF, parent).andExpect(status().isCreated());

		// Une classe archivée entre-temps doit être choisie à nouveau avant l'envoi.
		UUID replacement = world.schoolClass(school, "NEW");
		jdbc.update("UPDATE school_classes SET series = 'Littéraire' WHERE id = ?", replacement);
		jdbc.update("UPDATE school_classes SET enabled = FALSE WHERE id = ?", school.classId());
		send(post(REQUESTS + "/" + request + "/submit"), parent).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("CLASS_UNAVAILABLE"));
		send(put(REQUESTS + "/" + request), parent, details(replacement, "Zoé")).andExpect(status().isOk())
			.andExpect(jsonPath("$.request.requestedLevel").value(org.hamcrest.Matchers.endsWith(" · Littéraire")));
		// Demande saisie en texte libre avant le choix dans la liste.
		jdbc.update("UPDATE admission_requests SET requested_class_id = NULL, requested_level = 'CE1' WHERE id = ?", UUID.fromString(request));
		send(get(REQUESTS + "/" + request), parent).andExpect(status().isOk()).andExpect(jsonPath("$.request.requestedLevel").value("CE1"));
		send(post(REQUESTS + "/" + request + "/submit"), parent).andExpect(status().isConflict());
		send(put(REQUESTS + "/" + request), parent, details(replacement, "Zoé")).andExpect(status().isOk());
		send(post(REQUESTS + "/" + request + "/submit"), parent).andExpect(status().isOk());

		jdbc.update("UPDATE school_classes SET enabled = FALSE WHERE establishment_id = ?", other.id());
		send(put(other.url() + "/admission-settings"), staff(other), settings(true)).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("CLASS_REQUIRED"));
	}

	private static PaymentPlanTerms.Item item(String label, LocalDate due) {
		return new PaymentPlanTerms.Item(label, new PaymentPlanTerms.Value(null, new BigDecimal("50"), null),
			new PaymentPlanTerms.DateRule(PaymentPlanTerms.Anchor.FIXED, due, null), false, 0);
	}

	private UUID feeType(School school, DefaultTuitionFeeType type) {
		UUID id = world.bean(TuitionRepository.class).saveFeeType(new TuitionFeeTypeDraft(school.id(), type.code(), type.label(), true)).id();
		jdbc.update("UPDATE tuition_fee_types SET payment_priority = ? WHERE id = ?", type.ordinal() + 1, id);
		return id;
	}

	private UUID fee(School school, UUID type, String name, String amount, UUID schoolClass) {
		var tuition = world.bean(TuitionApplicationService.class);
		tuition.replacePaymentMethods(school.id(), List.of(new TuitionApplicationService.PaymentMethodInput("CASH", "Espèces")), SchoolWorld.PLATFORM);
		return tuition.createFee(school.id(), school.yearId(), new CreateTuitionFeeCommand(name, new BigDecimal(amount), "XAF",
			LocalDate.of(2039, 6, 30), type, schoolClass, null, null), SchoolWorld.PLATFORM).fee().id();
	}

	private ResultActions pay(School school, UUID student, UUID type, UUID fee, String amount, String staff) throws Exception {
		return send(post(school.yearUrl() + "/fee-collections").header("Idempotency-Key", UUID.randomUUID().toString()), staff,
			"{\"studentId\":\"" + student + "\",\"feeTypeId\":\"" + type + "\",\"feeId\":\"" + fee + "\",\"schoolClassId\":\"" + school.classId()
				+ "\",\"amount\":" + amount + ",\"paymentMethodCode\":\"CASH\"}");
	}

	private String statusOf(String request) {
		return jdbc.queryForObject("SELECT status FROM admission_requests WHERE id = ?", String.class, UUID.fromString(request));
	}

	private void assertPending(School school, UUID student, String staff, boolean expected) throws Exception {
		send(get(school.url() + "/students/" + student + "/pending-admission"), staff).andExpect(status().isOk())
			.andExpect(jsonPath("$.awaitingPayment").value(expected));
	}

	private School openSchool() throws Exception {
		School school = world.school();
		send(get(school.url() + "/admission-settings"), staff(school)).andExpect(status().isOk()).andExpect(jsonPath("$.open").value(false));
		send(put(school.url() + "/admission-settings"), staff(school), settings(true)).andExpect(status().isOk());
		return school;
	}

	private static String settings(boolean open) {
		return "{\"open\":" + open + ",\"instructions\":\"Dossier complet\",\"documentTypes\":["
			+ "{\"label\":\"Acte de naissance\",\"required\":true},{\"label\":\"Bulletin\",\"instructions\":\"Dernier trimestre\",\"required\":false}]}";
	}

	private String requiredType(School school) {
		return jdbc.queryForObject("SELECT id FROM admission_document_types WHERE establishment_id = ? AND required = TRUE AND active = TRUE",
			UUID.class, school.id()).toString();
	}

	private String submitted(School school, String parent) throws Exception {
		String request = JsonPath.read(body(create(school, parent).andExpect(status().isCreated())), "$.request.id");
		upload(request, requiredType(school), "acte.pdf", "application/pdf", PDF, parent).andExpect(status().isCreated());
		send(post(REQUESTS + "/" + request + "/submit"), parent).andExpect(status().isOk());
		return request;
	}

	private ResultActions create(School school, String parent) throws Exception {
		return send(post(REQUESTS), parent, "{\"establishmentId\":\"" + school.id() + "\",\"details\":" + details(school, "Zoé") + "}");
	}

	private static String details(School school, String firstName) {
		return details(school.classId(), firstName);
	}

	private static String details(UUID classId, String firstName) {
		return "{\"childFirstName\":\"" + firstName + "\",\"childLastName\":\"Mballa\",\"childDateOfBirth\":\"2018-04-02\","
			+ "\"requestedClassId\":\"" + classId + "\",\"relationship\":\"MOTHER\",\"phone\":\"+237 600000000\"}";
	}

	private ResultActions upload(String request, String type, String name, String media, byte[] bytes, String parent) throws Exception {
		return mvc.perform(multipart(REQUESTS + "/" + request + "/documents").file(new MockMultipartFile("file", name, media, bytes))
			.param("documentTypeId", type).header(HttpHeaders.AUTHORIZATION, bearer(parent)));
	}

	/** Compte créé par le parcours public. */
	private String parent() throws Exception {
		String email = email();
		register(email);
		confirm(tokenFrom(lastMail()), PASSWORD).andExpect(status().isNoContent());
		return email;
	}

	private String staff(School school) {
		String email = world.employee(school).email();
		jdbc.update("INSERT INTO security_user_roles (user_account_id, role_id) SELECT a.id, r.id FROM security_user_accounts a "
			+ "CROSS JOIN security_roles r WHERE a.username = ? AND r.code = 'ESTABLISHMENT_ADMIN' AND r.establishment_id IS NULL", email);
		return email;
	}

	private ResultActions register(String email) throws Exception {
		return register(email, "\" +237 611 22 33 44 \"");
	}

	private ResultActions register(String email, String phone) throws Exception {
		return mvc.perform(post(REGISTER).contentType(MediaType.APPLICATION_JSON)
			.content("{\"firstName\":\"Awa\",\"lastName\":\"Mballa\",\"email\":\"" + email + "\",\"phone\":" + phone + "}"));
	}

	private ResultActions confirm(String token, String password) throws Exception {
		return mvc.perform(post(REGISTER + "/confirm").contentType(MediaType.APPLICATION_JSON)
			.content("{\"token\":\"" + token + "\",\"password\":\"" + password + "\"}"));
	}

	/** L'invitation après paiement est traitée en arrière-plan. */
	private void awaitStatus(String request, String expected) throws Exception {
		for (int attempt = 0; attempt < 100 && !expected.equals(statusOf(request)); attempt++) {
			Thread.sleep(50);
		}
		assertEquals(expected, statusOf(request));
	}

	private MimeMessage lastMail() {
		var captor = ArgumentCaptor.forClass(MimeMessage.class);
		verify(mailSender, atLeastOnce()).send(captor.capture());
		return captor.getValue();
	}

	private static String tokenFrom(MimeMessage message) {
		return MailMessages.text(message).split("token=")[1].split("\\s")[0];
	}

	private int accounts(String email) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM security_user_accounts WHERE username = ?", Integer.class, email);
	}

	private static long files() throws Exception {
		try (var files = Files.list(storage)) { return files.count(); }
	}

	private static String email() {
		return "famille-" + UUID.randomUUID() + "@example.org";
	}

	private static String body(ResultActions actions) throws Exception {
		return actions.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
	}

	private String bearer(String username) {
		return "Bearer " + tokens.issue(UsernamePasswordAuthenticationToken.authenticated(username, null, List.of())).value();
	}

	private ResultActions send(MockHttpServletRequestBuilder request, String username) throws Exception {
		return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer(username)));
	}

	private ResultActions send(MockHttpServletRequestBuilder request, String username, String json) throws Exception {
		return send(request.contentType(MediaType.APPLICATION_JSON).content(json), username);
	}
}
