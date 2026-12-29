package com.galactique.gestionecole.studentimports.api;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.licenses.domain.LicenseFeature;
import com.galactique.gestionecole.schoolclasses.application.CreateSchoolClassCommand;
import com.galactique.gestionecole.schoolclasses.application.SchoolCatalogApplicationService;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYearRepository;
import com.galactique.gestionecole.studentimports.domain.StudentImportRepository;
import com.galactique.gestionecole.support.LicensedEstablishmentFixture;
import com.galactique.gestionecole.tuition.application.CreateTuitionFeeCommand;
import com.galactique.gestionecole.tuition.application.TuitionApplicationService;
import com.jayway.jsonpath.JsonPath;
import com.galactique.gestionecole.support.MailMessages;
import jakarta.mail.internet.MimeMessage;

@SpringBootTest(properties = "management.health.mail.enabled=false")
@AutoConfigureMockMvc
@ActiveProfiles("local")
class StudentImportControllerTests {
	private static final EmployeeActor ACTOR = new EmployeeActor("admin-tech");
	private static final String[] PERMISSIONS = {"can_student_import", "can_student_create", "can_enrollment_create",
		"can_guardian_link"};
	private static final String HEADER =
		"nom_eleve;prenom_eleve;date_naissance;classe;nom_tuteur;prenom_tuteur;type_tuteur;email_tuteur\n";

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired EstablishmentRepository schools;
	@Autowired LicenseApplicationService licenses;
	@Autowired AcademicYearRepository years;
	@Autowired SchoolCatalogApplicationService catalog;
	@Autowired TuitionApplicationService tuition;
	@Autowired StudentImportRepository imports;
	@MockitoBean JavaMailSender mailSender;

	@org.junit.jupiter.api.BeforeEach
	void createRealMessages() { MailMessages.createRealMessages(mailSender); }

	@Test
	void importsStudentsInTheBackgroundWithOutstandingFeesAndOneInvitationPerGuardian() throws Exception {
		var fixture = fixture();
		var feeType = tuition.createFeeType(fixture.schoolId(), "CUSTOM", "Custom", ACTOR);
		tuition.createFee(fixture.schoolId(), fixture.yearId(), new CreateTuitionFeeCommand("Annual", new BigDecimal("100"),
			"USD", LocalDate.of(2026, 10, 1), feeType.id(), null, null, null), ACTOR);
		String email = "parent-" + UUID.randomUUID() + "@example.org";

		String id = submit(fixture, HEADER
			+ "Ngo;Zoé;05/03/2015;sixieme a;Ngo;Hélène;Mère;" + email.toUpperCase() + "\n"
			+ "Ngo;Paul;2013-02-01;6 B;Ngo;Hélène;mere;" + email + "\n"
			+ "Eto;Marc;;Cinquième;Eto;Jean;;\n");

		awaitFinished(fixture, id).andExpect(jsonPath("$.status").value("COMPLETED"))
			.andExpect(jsonPath("$.totalRows").value(3)).andExpect(jsonPath("$.importedCount").value(3))
			.andExpect(jsonPath("$.invitationCount").value(1)).andExpect(jsonPath("$.failedInvitationCount").value(0))
			.andExpect(jsonPath("$.requestedBy").value("admin-tech")).andExpect(jsonPath("$.finishedAt").isNotEmpty())
			.andExpect(jsonPath("$.errors", hasSize(0)));
		verify(mailSender, timeout(5000).times(1)).send(any(MimeMessage.class));

		assertEquals(LocalDate.of(2015, 3, 5), jdbc.queryForObject(
			"SELECT date_of_birth FROM students WHERE establishment_id = ? AND first_name = 'Zoé'", LocalDate.class, fixture.schoolId()));
		assertEquals(List.of("B"), jdbc.queryForList("""
			SELECT r.code FROM enrollments e JOIN classrooms r ON r.id = e.classroom_id JOIN students s ON s.id = e.student_id
			WHERE s.establishment_id = ? AND s.first_name = 'Paul'""", String.class, fixture.schoolId()));
		assertEquals(3, jdbc.queryForObject("SELECT COUNT(*) FROM enrollments WHERE establishment_id = ? AND advance_accepted", Integer.class, fixture.schoolId()));
		assertEquals(3, jdbc.queryForObject("SELECT COUNT(*) FROM student_fee_charges WHERE establishment_id = ? AND amount = 100", Integer.class, fixture.schoolId()));
		assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM tuition_payments WHERE establishment_id = ?", Integer.class, fixture.schoolId()));

		UUID marc = jdbc.queryForObject("SELECT id FROM students WHERE establishment_id = ? AND first_name = 'Marc'", UUID.class, fixture.schoolId());
		mvc.perform(get("/api/v1/establishments/" + fixture.schoolId() + "/students/" + marc + "/guardians").with(admin("can_guardian_read")))
			.andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].lastName").value("Eto"))
			.andExpect(jsonPath("$[0].email").isEmpty()).andExpect(jsonPath("$[0].relationship").isEmpty());
	}

	@Test
	void importsTheCivilStatusAndRefusesANationalNumberUsedTwice() throws Exception {
		var fixture = fixture();
		String header = "nom_eleve;prenom_eleve;sexe;lieu_naissance;matricule_national;classe;nom_tuteur;prenom_tuteur\n";
		awaitFinished(fixture, submit(fixture, header + "Ngo;Awa;Féminin;Douala;ce 24-1;Cinquième;Ngo;Jean\n"))
			.andExpect(jsonPath("$.status").value("COMPLETED"));
		assertEquals(1, jdbc.queryForObject("""
			SELECT COUNT(*) FROM students WHERE establishment_id = ? AND gender = 'FEMALE' AND place_of_birth = 'Douala'
				AND national_student_number = 'CE24-1'""", Integer.class, fixture.schoolId()));

		awaitFinished(fixture, submit(fixture, header + "Eto;Un;M;;CE24-1;Cinquième;Eto;Jean\n"
			+ "Eto;Deux;X;;CE24-2;Cinquième;Eto;Jean\n" + "Eto;Trois;;;ce24-2;Cinquième;Eto;Jean\n"))
			.andExpect(jsonPath("$.status").value("FAILED"))
			.andExpect(jsonPath("$.errors[?(@.line == 2)].code", contains("STUDENT_ALREADY_EXISTS")))
			.andExpect(jsonPath("$.errors[?(@.line == 3)].column", contains("sexe")))
			.andExpect(jsonPath("$.errors[?(@.line == 4)].code", contains("DUPLICATE_IN_FILE")));
	}

	@Test
	void reportsEveryInvalidRowAndSavesNothing() throws Exception {
		var fixture = fixture();
		String email = "shared-" + UUID.randomUUID() + "@example.org";

		String id = submit(fixture, HEADER
			+ "Valide;Ada;01/01/2015;Cinquième;Tuteur;Un;Père;" + email + "\n"
			+ ";Bob;31/02/2015;Terminale;Tuteur;Deux;Voisin;pas-un-email\n"
			+ "Classe;Sans Salle;01/01/2999;Sixième;Autre;Nom;Tante;" + email + "\n"
			+ "VALIDE;Ada;2015-01-01;Cinquième;Tuteur;Un;;\n"
			+ "Quatre;Vide;;Quatrième;Tuteur;Un;;;surplus\n");

		awaitFinished(fixture, id).andExpect(jsonPath("$.status").value("FAILED"))
			.andExpect(jsonPath("$.failureCode").value("INVALID_ROWS")).andExpect(jsonPath("$.importedCount").value(0))
			.andExpect(jsonPath("$.errors[?(@.line == 2)]", hasSize(0)))
			.andExpect(jsonPath("$.errors[?(@.line == 3)].column", containsInAnyOrder("nom_eleve", "date_naissance", "classe", "type_tuteur", "email_tuteur")))
			.andExpect(jsonPath("$.errors[?(@.line == 4)].code", containsInAnyOrder("INVALID_VALUE", "GUARDIAN_CONFLICT")))
			.andExpect(jsonPath("$.errors[?(@.line == 5)].code", contains("DUPLICATE_IN_FILE")))
			.andExpect(jsonPath("$.errors[?(@.line == 6)].code", contains("TOO_MANY_COLUMNS")));
		assertNothingSaved(fixture);
		verifyNoInteractions(mailSender);
	}

	@Test
	void leavesStudentsBeyondTheClassroomCapacityUnassignedAndRefusesTheSameFileTwice() throws Exception {
		var fixture = fixture();
		String first = HEADER + "Un;Eleve;;Cinquième;Tuteur;T;;\nDeux;Eleve;;Cinquième;Tuteur;T;;\n";
		awaitFinished(fixture, submit(fixture, first + "Trois;Eleve;;Cinquième;Tuteur;T;;\n"))
			.andExpect(jsonPath("$.status").value("COMPLETED")).andExpect(jsonPath("$.importedCount").value(3))
			.andExpect(jsonPath("$.withoutClassroomCount").value(1));
		assertEquals(List.of("Trois"), unassigned(fixture));

		awaitFinished(fixture, submit(fixture, first.replace("Cinquième", "6A"))).andExpect(jsonPath("$.status").value("FAILED"))
			.andExpect(jsonPath("$.errors[*].code", contains("STUDENT_ALREADY_EXISTS", "STUDENT_ALREADY_EXISTS")));
	}

	@Test
	void importsStudentsWithoutClassroomThenAssignsThemOnceItExists() throws Exception {
		var fixture = fixture();
		awaitFinished(fixture, submit(fixture, HEADER
			+ "SansSalle;Eleve;;Quatrième;Tuteur;T;;\n"
			+ "SalleFuture;Eleve;;Quatrième C;Tuteur;T;;\n"
			+ "APreciser;Eleve;;Sixième;Tuteur;T;;\n"
			+ "Affecte;Eleve;;Sixième A;Tuteur;T;;\n"))
			.andExpect(jsonPath("$.status").value("COMPLETED")).andExpect(jsonPath("$.importedCount").value(4))
			.andExpect(jsonPath("$.withoutClassroomCount").value(3)).andExpect(jsonPath("$.errors", hasSize(0)));
		assertEquals(List.of("APreciser", "SalleFuture", "SansSalle"), unassigned(fixture));

		String school = "/api/v1/establishments/" + fixture.schoolId();
		String year = school + "/school-years/" + fixture.yearId();
		UUID fourth = jdbc.queryForObject("SELECT id FROM school_classes WHERE establishment_id = ? AND code = '4'", UUID.class, fixture.schoolId());
		mvc.perform(get(school + "/classes?academicYearId=" + fixture.yearId()).with(admin("can_school_class_read")))
			.andExpect(status().isOk()).andExpect(jsonPath("$[?(@.code == '4')].enrolledStudentCount", contains(2)))
			.andExpect(jsonPath("$[?(@.code == '4')].classroomCount", contains(0)))
			.andExpect(jsonPath("$[?(@.code == '6')].enrolledStudentCount", contains(2)));

		var room = catalog.createClassroom(fixture.schoolId(), fixture.yearId(), fourth, "C", "Quatrième C", 30, ACTOR);
		String roster = year + "/classes/" + fourth + "/students";
		mvc.perform(get(roster).with(admin("can_enrollment_read"))).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(2)));
		mvc.perform(get(roster + "?classroomId=" + room.id()).with(admin("can_enrollment_read")))
			.andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));

		UUID enrollment = jdbc.queryForObject("SELECT e.id FROM enrollments e JOIN students s ON s.id = e.student_id WHERE s.establishment_id = ? AND s.last_name = 'SalleFuture'", UUID.class, fixture.schoolId());
		mvc.perform(get(year + "/enrollments").with(admin("can_enrollment_read"))).andExpect(status().isOk())
			.andExpect(jsonPath("$[?(@.id == '" + enrollment + "')].classroomId", contains(org.hamcrest.Matchers.nullValue())));
		mvc.perform(patch(year + "/enrollments/" + enrollment).with(admin("can_enrollment_update"))
			.contentType(MediaType.APPLICATION_JSON).content("{\"classroomId\":\"" + room.id() + "\"}"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.classroomId").value(room.id().toString()));
		mvc.perform(get(roster + "?classroomId=" + room.id()).with(admin("can_enrollment_read")))
			.andExpect(status().isOk()).andExpect(jsonPath("$[*].lastName", contains("SalleFuture")));
	}

	@Test
	void keepsTheImportWhenAnInvitationCannotBeSent() throws Exception {
		var fixture = fixture();
		doThrow(new MailSendException("smtp down")).when(mailSender).send(any(MimeMessage.class));
		String id = submit(fixture, HEADER + "Un;Eleve;;6A;Tuteur;T;Oncle;t-" + UUID.randomUUID() + "@example.org\n");
		awaitFinished(fixture, id).andExpect(jsonPath("$.status").value("COMPLETED")).andExpect(jsonPath("$.importedCount").value(1));
		verify(mailSender, timeout(5000)).send(any(MimeMessage.class));
		for (int attempt = 0; attempt < 100 && imports.find(fixture.schoolId(), fixture.yearId(), UUID.fromString(id))
			.orElseThrow().failedInvitationCount() == 0; attempt++) {
			Thread.sleep(50);
		}
		read(fixture, id).andExpect(jsonPath("$.failedInvitationCount").value(1));
	}

	@Test
	void rejectsAnUnreadableFileImmediately() throws Exception {
		var fixture = fixture();
		mvc.perform(multipart(fixture.url()).file(file("nom;prenom\nA;B")).with(admin(PERMISSIONS)))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").isNotEmpty());
		mvc.perform(multipart(fixture.url()).with(admin(PERMISSIONS))).andExpect(status().isBadRequest());
		assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM student_imports WHERE establishment_id = ?", Integer.class, fixture.schoolId()));
	}

	@Test
	void enforcesPermissionsLicenseAndEstablishmentBoundaries() throws Exception {
		var fixture = fixture();
		var other = fixture();
		String csv = HEADER + "Un;Eleve;;6A;Tuteur;T;;\n";
		for (String missing : PERMISSIONS) {
			String[] granted = Arrays.stream(PERMISSIONS).filter(permission -> !permission.equals(missing)).toArray(String[]::new);
			mvc.perform(multipart(fixture.url()).file(file(csv)).with(admin(granted))).andExpect(status().isForbidden());
		}
		String foreignYear = "/api/v1/establishments/" + fixture.schoolId() + "/school-years/" + other.yearId() + "/student-imports";
		mvc.perform(multipart(foreignYear).file(file(csv)).with(admin(PERMISSIONS))).andExpect(status().isNotFound());

		String id = submit(fixture, csv);
		awaitFinished(fixture, id).andExpect(jsonPath("$.status").value("COMPLETED"));
		mvc.perform(get(other.url() + "/" + id).with(admin("can_student_import"))).andExpect(status().isNotFound());
		mvc.perform(get(fixture.url() + "/" + id).with(admin("can_student_read"))).andExpect(status().isForbidden());

		var offer = licenses.createOffer("NO-STUDENT-" + UUID.randomUUID().toString().substring(0, 8), "Catalog only",
			Set.of(LicenseFeature.SCHOOL_MANAGEMENT));
		jdbc.update("UPDATE platform_licenses SET offer_id = ? WHERE establishment_id = ?", offer.id(), fixture.schoolId());
		mvc.perform(multipart(fixture.url()).file(file(csv)).with(admin(PERMISSIONS))).andExpect(status().isForbidden());
	}

	@Test
	void importsTheMaximumNumberOfStudents() throws Exception {
		var fixture = fixture();
		var csv = new StringBuilder(HEADER);
		for (int index = 0; index < 500; index++) {
			csv.append("Nom").append(index).append(";Eleve;;6A;Tuteur;T").append(index).append(";Autre;\n");
		}
		awaitFinished(fixture, submit(fixture, csv.toString())).andExpect(jsonPath("$.status").value("COMPLETED"))
			.andExpect(jsonPath("$.importedCount").value(500));
	}

	@Test
	void keepsEveryLinkAndChargeWhenTheFileSpansSeveralBatches() throws Exception {
		var fixture = fixture();
		var feeType = tuition.createFeeType(fixture.schoolId(), "CUSTOM", "Custom", ACTOR);
		tuition.createFee(fixture.schoolId(), fixture.yearId(), new CreateTuitionFeeCommand("Annual", new BigDecimal("100"),
			"USD", LocalDate.of(2026, 10, 1), feeType.id(), null, null, null), ACTOR);
		String email = "batch-" + UUID.randomUUID() + "@example.org";

		awaitFinished(fixture, submit(fixture, HEADER + rows(45, email))).andExpect(jsonPath("$.status").value("COMPLETED"))
			.andExpect(jsonPath("$.importedCount").value(45)).andExpect(jsonPath("$.invitationCount").value(1));

		assertEquals(45, jdbc.queryForObject("""
			SELECT COUNT(*) FROM guardian_student_links l JOIN guardians g ON g.id = l.guardian_id
			WHERE g.email = ? AND l.relationship = 'UNCLE'""", Integer.class, email));
		assertEquals(45, jdbc.queryForObject("SELECT COUNT(*) FROM student_fee_charges WHERE establishment_id = ? AND amount = 100",
			Integer.class, fixture.schoolId()));
	}

	@Test
	void rollsBackBatchesAlreadyWrittenWhenALaterRowFails() throws Exception {
		var fixture = fixture();
		String email = "disabled-" + UUID.randomUUID() + "@example.org";
		var otherSchool = fixture();
		awaitFinished(otherSchool, submit(otherSchool, HEADER + "Autre;Enfant;;6A;Tuteur;T;Oncle;" + email + "\n"))
			.andExpect(jsonPath("$.status").value("COMPLETED"));
		assertEquals(1, jdbc.update("UPDATE guardians SET enabled = FALSE WHERE email = ?", email));

		awaitFinished(fixture, submit(fixture, HEADER + rows(44, "") + "Dernier;Eleve;;6A;Tuteur;T;Oncle;" + email + "\n"))
			.andExpect(jsonPath("$.status").value("FAILED")).andExpect(jsonPath("$.importedCount").value(0))
			.andExpect(jsonPath("$.errors[*].code", contains("GUARDIAN_CONFLICT"))).andExpect(jsonPath("$.errors[0].line").value(46));
		assertNothingSaved(fixture);
	}

	@Test
	void closesImportsInterruptedByAShutdown() throws Exception {
		var fixture = fixture();
		var pending = imports.create(fixture.schoolId(), fixture.yearId(), 1, "admin-tech", Instant.now());
		imports.failUnfinished(Instant.now());
		read(fixture, pending.id().toString()).andExpect(jsonPath("$.status").value("FAILED"))
			.andExpect(jsonPath("$.failureCode").value("INTERRUPTED"));
	}

	@Autowired com.galactique.gestionecole.tuition.application.PaymentScheduleManager paymentSchedules;

	@Test
	void anImportWithADeferralToApproveNeedsAReasonAndTheOverridePermission() throws Exception {
		var fixture = fixture();
		var feeType = tuition.createFeeType(fixture.schoolId(), "CUSTOM", "Custom", ACTOR);
		var terms = new com.galactique.gestionecole.tuition.domain.PaymentPlanTerms(
			com.galactique.gestionecole.tuition.domain.PaymentPlanTerms.Mode.DEFERRED,
			com.galactique.gestionecole.tuition.domain.PaymentPlanTerms.ChargeMode.ANNUAL, null, null, false, null, null, true, false,
			List.of(new com.galactique.gestionecole.tuition.domain.PaymentPlanTerms.Item("Solde", null,
				new com.galactique.gestionecole.tuition.domain.PaymentPlanTerms.DateRule(
					com.galactique.gestionecole.tuition.domain.PaymentPlanTerms.Anchor.FIXED, LocalDate.of(2027, 5, 15), null), false, 5)),
			null, null, null, null, null, 5);
		var fee = tuition.createFee(fixture.schoolId(), fixture.yearId(), new CreateTuitionFeeCommand("Annual", new BigDecimal("100"),
			"USD", LocalDate.of(2027, 5, 15), feeType.id(), null, null, null), ACTOR).fee();
		paymentSchedules.createFeePlan(fee, terms, "admin-tech");
		String csv = HEADER + "Un;Eleve;;6A;Tuteur;T;;\n";
		awaitFinished(fixture, submit(fixture, csv)).andExpect(jsonPath("$.status").value("FAILED"));
		assertNothingSaved(fixture);

		var withReason = multipart(fixture.url()).file(file(csv)).param("deferralApprovalReason", "Accord de la direction");
		mvc.perform(withReason.with(admin(PERMISSIONS))).andExpect(status().isForbidden());
		String[] granted = Arrays.copyOf(PERMISSIONS, PERMISSIONS.length + 1);
		granted[PERMISSIONS.length] = "can_payment_schedule_override";
		String response = mvc.perform(multipart(fixture.url()).file(file(csv)).param("deferralApprovalReason", "Accord de la direction")
			.with(admin(granted))).andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
		awaitFinished(fixture, JsonPath.read(response, "$.id")).andExpect(jsonPath("$.status").value("COMPLETED"));
	}

	private Fixture fixture() {
		var school = LicensedEstablishmentFixture.create(schools, licenses, "IMP-" + UUID.randomUUID().toString().substring(0, 8), "Import School");
		var year = years.save(school.id(), "2026-2027", LocalDate.of(2026, 9, 1), LocalDate.of(2027, 6, 30));
		var sixth = catalog.createClass(school.id(), new CreateSchoolClassCommand("6", "Sixième", null), ACTOR);
		catalog.createClassroom(school.id(), year.id(), sixth.id(), "A", "Sixième A", 600, ACTOR);
		catalog.createClassroom(school.id(), year.id(), sixth.id(), "6A", "6A", 600, ACTOR);
		catalog.createClassroom(school.id(), year.id(), sixth.id(), "B", "Salle B", 40, ACTOR);
		var fifth = catalog.createClass(school.id(), new CreateSchoolClassCommand("5", "Cinquième", null), ACTOR);
		catalog.createClassroom(school.id(), year.id(), fifth.id(), "U", "Salle unique", 2, ACTOR);
		catalog.createClass(school.id(), new CreateSchoolClassCommand("4", "Quatrième", null), ACTOR);
		return new Fixture(school.id(), year.id());
	}

	private String submit(Fixture fixture, String csv) throws Exception {
		String response = mvc.perform(multipart(fixture.url()).file(file(csv)).with(admin(PERMISSIONS)))
			.andExpect(status().isAccepted()).andExpect(jsonPath("$.status").value("PENDING")).andExpect(header().exists("Location"))
			.andReturn().getResponse().getContentAsString();
		String id = JsonPath.read(response, "$.id");
		return id;
	}

	private ResultActions read(Fixture fixture, String id) throws Exception {
		return mvc.perform(get(fixture.url() + "/" + id).with(admin("can_student_import"))).andExpect(status().isOk());
	}

	private static String rows(int count, String guardianEmail) {
		var rows = new StringBuilder();
		for (int index = 0; index < count; index++) {
			rows.append("Nom").append(index).append(";Eleve;;6A;Tuteur;T;Oncle;").append(guardianEmail).append('\n');
		}
		return rows.toString();
	}

	/** Le délai ne sert qu’à détecter un blocage : il reste large pour un agent d’intégration lent. */
	private ResultActions awaitFinished(Fixture fixture, String id) throws Exception {
		long started = System.nanoTime();
		while (System.nanoTime() - started < 180_000_000_000L) {
			ResultActions result = read(fixture, id);
			String status = JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.status");
			if (Set.of("COMPLETED", "FAILED").contains(status)) {
				return result;
			}
			Thread.sleep(100);
		}
		return fail("The import did not finish");
	}

	private List<String> unassigned(Fixture fixture) {
		return jdbc.queryForList("""
			SELECT s.last_name FROM enrollments e JOIN students s ON s.id = e.student_id
			WHERE e.establishment_id = ? AND e.classroom_id IS NULL ORDER BY s.last_name""", String.class, fixture.schoolId());
	}

	private void assertNothingSaved(Fixture fixture) {
		for (String table : List.of("students", "enrollments", "student_fee_charges")) {
			assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE establishment_id = ?", Integer.class, fixture.schoolId()), table);
		}
	}

	private static MockMultipartFile file(String csv) {
		return new MockMultipartFile("file", "eleves.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));
	}

	private static RequestPostProcessor admin(String... permissions) {
		return user("admin-tech").authorities(Arrays.stream(permissions).map(SimpleGrantedAuthority::new).toList());
	}

	private record Fixture(UUID schoolId, UUID yearId) {
		String url() { return "/api/v1/establishments/" + schoolId + "/school-years/" + yearId + "/student-imports"; }
	}
}
