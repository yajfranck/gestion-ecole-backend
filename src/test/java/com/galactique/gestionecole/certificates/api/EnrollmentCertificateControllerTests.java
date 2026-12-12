package com.galactique.gestionecole.certificates.api;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.enrollments.application.EnrollmentApplicationService;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.guardians.domain.GuardianRepository;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.licenses.domain.LicenseFeature;
import com.galactique.gestionecole.schoolclasses.application.CreateSchoolClassCommand;
import com.galactique.gestionecole.schoolclasses.application.SchoolCatalogApplicationService;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYearRepository;
import com.galactique.gestionecole.students.domain.StudentRepository;
import com.galactique.gestionecole.support.LicensedEstablishmentFixture;

import jakarta.mail.Message;
import jakarta.mail.Multipart;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;

@SpringBootTest(properties = "management.health.mail.enabled=false")
@AutoConfigureMockMvc
@ActiveProfiles("local")
class EnrollmentCertificateControllerTests {
	private static final EmployeeActor ACTOR = new EmployeeActor("admin-tech");
	private static final String READ = "can_enrollment_certificate_read";
	private static final String SEND = "can_enrollment_certificate_send";

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired EstablishmentRepository schools;
	@Autowired LicenseApplicationService licenses;
	@Autowired AcademicYearRepository years;
	@Autowired SchoolCatalogApplicationService catalog;
	@Autowired StudentRepository students;
	@Autowired EnrollmentApplicationService enrollments;
	@Autowired GuardianRepository guardians;
	@MockitoBean JavaMailSender mailSender;

	@BeforeEach
	void createRealMessages() {
		when(mailSender.createMimeMessage()).thenAnswer(call -> new MimeMessage(Session.getInstance(new Properties())));
	}

	@Test
	void downloadsTheCertificateEvenAfterTheStudentIsArchivedButNotForADisabledYear() throws Exception {
		var fixture = fixture();
		byte[] pdf = mvc.perform(get(fixture.url() + "/pdf").with(admin(READ))).andExpect(status().isOk())
			.andExpect(header().string("Content-Type", "application/pdf"))
			.andExpect(header().string("Cache-Control", containsString("no-store")))
			.andExpect(header().string("Content-Disposition", containsString("certificat-scolarite-STU-")))
			.andReturn().getResponse().getContentAsByteArray();
		assertEquals("%PDF", new String(pdf, 0, 4));
		assertFalse(text(pdf).contains("Fait le"));

		jdbc.update("UPDATE students SET enabled = FALSE WHERE id = ?", fixture.studentId());
		mvc.perform(get(fixture.url() + "/pdf").with(admin(READ))).andExpect(status().isOk());
		jdbc.update("UPDATE academic_years SET enabled = FALSE WHERE id = ?", fixture.yearId());
		mvc.perform(get(fixture.url() + "/pdf").with(admin(READ))).andExpect(status().isNotFound());
	}

	@Test
	void certifiesAStudentWhoHasNoClassroomYet() throws Exception {
		var fixture = fixture();
		jdbc.update("UPDATE enrollments SET classroom_id = NULL WHERE student_id = ?", fixture.studentId());
		byte[] pdf = mvc.perform(get(fixture.url() + "/pdf").with(admin(READ))).andExpect(status().isOk())
			.andReturn().getResponse().getContentAsByteArray();
		assertTrue(text(pdf).contains("Salle Non renseignée"), text(pdf));
	}

	@Test
	void refusesACertificateWithoutAnActiveEnrollment() throws Exception {
		var fixture = fixture();
		UUID notEnrolled = students.save(fixture.schoolId(), "Not", "Enrolled").id();
		mvc.perform(get(fixture.url().replace(fixture.studentId().toString(), notEnrolled.toString()) + "/pdf").with(admin(READ)))
			.andExpect(status().isNotFound());
		jdbc.update("UPDATE enrollments SET status = 'CANCELLED', cancelled_at = CURRENT_TIMESTAMP, cancelled_by = 'x', cancellation_reason = 'x' WHERE student_id = ?", fixture.studentId());
		mvc.perform(get(fixture.url() + "/pdf").with(admin(READ))).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("ENROLLMENT_NOT_ACTIVE"));
	}

	@Test
	void emailsThePdfToLinkedGuardiansAndReportsThoseWithoutAddress() throws Exception {
		var fixture = fixture();
		String email = "parent-" + UUID.randomUUID() + "@example.org";
		UUID withEmail = guardian(fixture.studentId(), email);
		UUID withoutEmail = guardian(fixture.studentId(), null);
		jdbc.update("UPDATE establishments SET city = 'Douala' WHERE id = ?", fixture.schoolId());

		send(fixture, null).andExpect(status().isOk()).andExpect(jsonPath("$.deliveries", hasSize(2)))
			.andExpect(jsonPath("$.deliveries[?(@.status == 'SENT')].guardianId", containsInAnyOrder(withEmail.toString())))
			.andExpect(jsonPath("$.deliveries[?(@.status == 'NO_EMAIL')].guardianId", containsInAnyOrder(withoutEmail.toString())));

		var captor = ArgumentCaptor.forClass(MimeMessage.class);
		verify(mailSender).send(captor.capture());
		var message = captor.getValue();
		message.saveChanges();
		assertEquals(email, message.getRecipients(Message.RecipientType.TO)[0].toString());
		assertEquals(1, message.getAllRecipients().length);
		assertEquals("Certificat de scolarité - année 2026-2027", message.getSubject());
		var attachment = ((Multipart) message.getContent()).getBodyPart(1);
		assertTrue(attachment.getFileName().endsWith(".pdf"));
		String certificate = text(attachment.getInputStream().readAllBytes());
		assertTrue(certificate.matches(".*Fait le \\S+ \\S+ \\d{4} à Douala.*"), certificate);

		send(fixture, withoutEmail).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("GUARDIAN_EMAIL_MISSING"));
	}

	@Test
	void neverEmailsAGuardianWhoIsNotLinkedToTheStudent() throws Exception {
		var fixture = fixture();
		guardian(fixture.studentId(), "own-" + UUID.randomUUID() + "@example.org");
		UUID stranger = guardian(fixture().studentId(), "stranger-" + UUID.randomUUID() + "@example.org");
		send(fixture, stranger).andExpect(status().isNotFound());
		mvc.perform(post(fixture.url() + "/email").with(admin(SEND)).contentType(MediaType.APPLICATION_JSON)
			.content("{\"guardianIds\":[null]}")).andExpect(status().isBadRequest());
		verify(mailSender, never()).send(any(MimeMessage.class));
	}

	@Test
	void reportsAMailServerFailure() throws Exception {
		var fixture = fixture();
		UUID first = guardian(fixture.studentId(), "a-" + UUID.randomUUID() + "@example.org");
		doThrow(new MailSendException("smtp down")).when(mailSender).send(any(MimeMessage.class));
		send(fixture, first).andExpect(status().isBadGateway());

		guardian(fixture.studentId(), "b-" + UUID.randomUUID() + "@example.org");
		org.mockito.Mockito.doNothing().doThrow(new MailSendException("smtp down")).when(mailSender).send(any(MimeMessage.class));
		send(fixture, null).andExpect(status().isOk())
			.andExpect(jsonPath("$.deliveries[*].status", containsInAnyOrder("SENT", "FAILED")));
		verify(mailSender, times(3)).send(any(MimeMessage.class));
	}

	@Test
	void enforcesPermissionsLicenseAndEstablishmentBoundaries() throws Exception {
		var fixture = fixture();
		var other = fixture();
		guardian(fixture.studentId(), "p-" + UUID.randomUUID() + "@example.org");
		mvc.perform(get(fixture.url() + "/pdf").with(admin(SEND))).andExpect(status().isForbidden());
		mvc.perform(post(fixture.url() + "/email").with(admin(READ))).andExpect(status().isForbidden());
		String foreign = fixture.url().replace(fixture.schoolId().toString(), other.schoolId().toString());
		mvc.perform(get(foreign + "/pdf").with(admin(READ))).andExpect(status().isNotFound());
		mvc.perform(post(foreign + "/email").with(admin(SEND))).andExpect(status().isNotFound());

		var offer = licenses.createOffer("NO-STUDENT-" + UUID.randomUUID().toString().substring(0, 8), "Catalog only",
			Set.of(LicenseFeature.SCHOOL_MANAGEMENT));
		jdbc.update("UPDATE platform_licenses SET offer_id = ? WHERE establishment_id = ?", offer.id(), fixture.schoolId());
		mvc.perform(get(fixture.url() + "/pdf").with(admin(READ))).andExpect(status().isForbidden());
		mvc.perform(post(fixture.url() + "/email").with(admin(SEND))).andExpect(status().isForbidden());
		verify(mailSender, never()).send(any(MimeMessage.class));
	}

	private static String text(byte[] pdf) throws Exception {
		try (var reader = new PdfReader(pdf)) {
			return new PdfTextExtractor(reader).getTextFromPage(1).replaceAll("[\\s\\u00A0]+", " ");
		}
	}

	private ResultActions send(Fixture fixture, UUID guardianId) throws Exception {
		var request = post(fixture.url() + "/email").with(admin(SEND));
		if (guardianId != null) {
			request.contentType(MediaType.APPLICATION_JSON).content("{\"guardianIds\":[\"" + guardianId + "\"]}");
		}
		return mvc.perform(request);
	}

	private UUID guardian(UUID studentId, String email) {
		UUID id = guardians.save("Grace", "Hopper", email).id();
		guardians.link(id, studentId);
		return id;
	}

	private Fixture fixture() {
		var school = LicensedEstablishmentFixture.create(schools, licenses, "CRT-" + UUID.randomUUID().toString().substring(0, 8), "Certificate School");
		var year = years.save(school.id(), "2026-2027", LocalDate.of(2026, 9, 1), LocalDate.of(2027, 6, 30));
		var schoolClass = catalog.createClass(school.id(), new CreateSchoolClassCommand("6", "Sixième", null), ACTOR);
		var room = catalog.createClassroom(school.id(), year.id(), schoolClass.id(), "A", "Sixième A", 40, ACTOR);
		var student = students.save(school.id(), "Ada", "Exemple", LocalDate.of(2015, 3, 5));
		enrollments.createImported(school.id(), year.id(), student.id(), schoolClass.id(), room.id(), ACTOR);
		return new Fixture(school.id(), year.id(), student.id());
	}

	private static RequestPostProcessor admin(String... permissions) {
		return user("admin-tech").authorities(Arrays.stream(permissions).map(SimpleGrantedAuthority::new).toList());
	}

	private record Fixture(UUID schoolId, UUID yearId, UUID studentId) {
		String url() {
			return "/api/v1/establishments/" + schoolId + "/school-years/" + yearId + "/students/" + studentId + "/enrollment-certificate";
		}
	}
}
