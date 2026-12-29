package com.galactique.gestionecole.guardians.api;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.galactique.gestionecole.employees.application.CreateEmployeeCommand;
import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.employees.application.EmployeeApplicationService;
import com.galactique.gestionecole.employees.application.EmployeeInvitationMailer;
import com.galactique.gestionecole.employees.domain.Employee;
import com.galactique.gestionecole.establishments.domain.Establishment;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.establishments.domain.EstablishmentType;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.positions.application.PositionApplicationService;
import com.galactique.gestionecole.security.application.CreateRoleCommand;
import com.galactique.gestionecole.security.application.EstablishmentRoleApplicationService;
import com.galactique.gestionecole.support.MailMessages;
import jakarta.mail.internet.MimeMessage;

@SpringBootTest(properties = "management.health.mail.enabled=false")
@AutoConfigureMockMvc
@ActiveProfiles("local")
class GuardianChildPortalControllerTests {
	private static final Pattern INVITATION_TOKEN = Pattern.compile("#token=([A-Za-z0-9_-]+)");
	private static final String PARENT_PASSWORD = "parent-portal-password";

	private final MockMvc mockMvc;
	private final EstablishmentRepository establishmentRepository;
	private final EstablishmentRoleApplicationService establishmentRoleApplicationService;
	private final PositionApplicationService positionApplicationService;
	private final EmployeeApplicationService employeeApplicationService;
	private final LicenseApplicationService licenseApplicationService;

	@Autowired
	private org.springframework.jdbc.core.JdbcTemplate jdbc;

	@Autowired
	private org.springframework.context.ApplicationContext context;

	@MockitoBean
	private JavaMailSender mailSender;

	@org.junit.jupiter.api.BeforeEach
	void createRealMessages() { MailMessages.createRealMessages(mailSender); }

	@MockitoBean
	private EmployeeInvitationMailer employeeInvitationMailer;

	@Autowired
	GuardianChildPortalControllerTests(MockMvc mockMvc, EstablishmentRepository establishmentRepository,
		EstablishmentRoleApplicationService establishmentRoleApplicationService,
		PositionApplicationService positionApplicationService, EmployeeApplicationService employeeApplicationService,
		LicenseApplicationService licenseApplicationService) {
		this.mockMvc = mockMvc;
		this.establishmentRepository = establishmentRepository;
		this.establishmentRoleApplicationService = establishmentRoleApplicationService;
		this.positionApplicationService = positionApplicationService;
		this.employeeApplicationService = employeeApplicationService;
		this.licenseApplicationService = licenseApplicationService;
	}

	@Test
	void linkedGuardianGetsChildSummaryFeesAndOnlyCommunicableAttendance() throws Exception {
		Establishment establishment = createEstablishment();
		String base = "/api/v1/establishments/" + establishment.id();
		String studentId = createStudent(base, "Ada");
		String unlinkedStudentId = createStudent(base, "Unlinked");
		String academicYearId = createAcademicYear(base);
		String schoolClassId = createClass(base, academicYearId);
		createEnrollment(base, academicYearId, studentId, schoolClassId);
		createEnrollment(base, academicYearId, unlinkedStudentId, schoolClassId);
		String attendanceWriterToken = createAttendanceWriterLogin(establishment);

		String parentEmail = "parent-" + UUID.randomUUID() + "@example.org";
		linkGuardian(establishment, studentId, parentEmail);
		String parentToken = acceptGuardianInvitationAndLogin(parentEmail);

		String feeTypeId = createFeeType(base);
		configureCashPayment(base);
		String feeId = createTuitionFee(base, academicYearId, feeTypeId, schoolClassId,
			"Tuition USD", "100", "USD");
		createTuitionFee(base, academicYearId, feeTypeId, schoolClassId, "Activity EUR", "30", "EUR");
		String chargeId = JsonPath.read(mockMvc.perform(get(base + "/school-years/" + academicYearId + "/students/" + studentId + "/tuition-fees")
			.with(admin("can_tuition_read")))
			.andReturn().getResponse().getContentAsString(), "$[0].id");
		mockMvc.perform(post(base + "/school-years/" + academicYearId + "/students/" + studentId + "/tuition-fees/" + chargeId + "/payments")
			.with(admin("can_payment_record"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"amount\":25,\"paymentMethodCode\":\"CASH\"}"))
			.andExpect(status().isCreated());

		String attendanceClassroomId = JsonPath.read(mockMvc.perform(get(base + "/school-years/" + academicYearId
			+ "/classes/" + schoolClassId + "/classrooms").with(admin("can_school_class_read")))
			.andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$[0].id");
		mockMvc.perform(put(attendanceUrl(establishment.id(), academicYearId, schoolClassId, "2026-02-12"))
			.header("Authorization", bearer(attendanceWriterToken))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"classroomId\":\"" + attendanceClassroomId + "\",\"entries\":[{\"studentId\":\"" + studentId
				+ "\",\"status\":\"ABSENT\",\"absenceJustified\":true,"
				+ "\"comment\":\"Internal note\",\"parentComment\":\"Maladie signalée\"}]}"))
			.andExpect(status().isOk());

		String portalBase = base + "/guardians/me/children/" + studentId;
		mockMvc.perform(get(portalBase + "/school-years/" + academicYearId + "/summary")
			.header("Authorization", bearer(parentToken)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.studentNumber").value(matchesPattern("STU-[0-9]{8,}")))
			.andExpect(jsonPath("$.schoolClassId").value(schoolClassId))
			.andExpect(jsonPath("$.balances", hasSize(2)))
			.andExpect(jsonPath("$.balances[0].currency").value("EUR"))
			.andExpect(jsonPath("$.balances[1].currency").value("USD"))
			.andExpect(jsonPath("$.balances[1].amountPaid").value(25.00));

		mockMvc.perform(get(portalBase + "/school-years/" + academicYearId + "/tuition-fees")
			.header("Authorization", bearer(parentToken)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$", hasSize(2)))
			.andExpect(jsonPath("$[*].studentId").doesNotExist());

		// Le paiement ci-dessus est horodaté au jour courant : la fenêtre suit le mois en cours.
		LocalDate today = LocalDate.now();
		mockMvc.perform(get(portalBase + "/school-years/" + academicYearId + "/tuition-fees/"
			+ chargeId + "/payments?from=" + today.withDayOfMonth(1)
			+ "&to=" + today.withDayOfMonth(today.lengthOfMonth()))
			.header("Authorization", bearer(parentToken)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$", hasSize(1)))
			.andExpect(jsonPath("$[0].amount").value(25.00))
			.andExpect(jsonPath("$[0].recordedBy").doesNotExist());

		mockMvc.perform(get(portalBase + "/school-years/" + academicYearId
			+ "/attendance?from=2026-02-01&to=2026-02-28")
			.header("Authorization", bearer(parentToken)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.records", hasSize(1)))
			.andExpect(jsonPath("$.records[0].status").value("ABSENT"))
			.andExpect(jsonPath("$.records[0].parentComment").value("Maladie signalée"))
			.andExpect(jsonPath("$.records[0].comment").doesNotExist())
			.andExpect(jsonPath("$.records[0].createdBy").doesNotExist());

		mockMvc.perform(get(base + "/guardians/me/children/" + unlinkedStudentId
			+ "/school-years/" + academicYearId + "/summary")
			.header("Authorization", bearer(parentToken)))
			.andExpect(status().isNotFound());
		mockMvc.perform(get(base + "/guardians/me/children/" + unlinkedStudentId
			+ "/school-years/" + academicYearId + "/attendance?from=2026-02-01&to=2026-02-28")
			.header("Authorization", bearer(parentToken)))
			.andExpect(status().isNotFound());
	}

	@Test
	void aGuardianDownloadsTheReceiptAndCertificateAndReadsTheTimetableOfTheirChildOnly() throws Exception {
		Establishment establishment = createEstablishment();
		String base = "/api/v1/establishments/" + establishment.id();
		String studentId = createStudent(base, "Ada");
		String otherId = createStudent(base, "Other");
		String yearId = createAcademicYear(base);
		String classId = createClass(base, yearId);
		createEnrollment(base, yearId, studentId, classId);
		createEnrollment(base, yearId, otherId, classId);
		String email = "parent-" + UUID.randomUUID() + "@example.org";
		linkGuardian(establishment, studentId, email);
		String token = bearer(acceptGuardianInvitationAndLogin(email));
		configureCashPayment(base);
		createTuitionFee(base, yearId, createFeeType(base), classId, "Tuition", "100", "XAF");
		String payment = pay(base, yearId, studentId);
		String otherPayment = pay(base, yearId, otherId);
		String child = base + "/guardians/me/children/" + studentId + "/school-years/" + yearId;
		String other = base + "/guardians/me/children/" + otherId + "/school-years/" + yearId;

		mockMvc.perform(get(child + "/payments/" + payment + "/receipt/pdf").header("Authorization", token))
			.andExpect(status().isOk()).andExpect(content().contentType(MediaType.APPLICATION_PDF));
		mockMvc.perform(get(child + "/payments/" + otherPayment + "/receipt/pdf").header("Authorization", token))
			.andExpect(status().isNotFound());
		mockMvc.perform(get(other + "/payments/" + otherPayment + "/receipt/pdf").header("Authorization", token))
			.andExpect(status().isNotFound());

		mockMvc.perform(get(child + "/enrollment-certificate").header("Authorization", token))
			.andExpect(status().isOk()).andExpect(jsonPath("$.available").value(true));
		mockMvc.perform(get(child + "/enrollment-certificate/pdf").header("Authorization", token))
			.andExpect(status().isOk()).andExpect(content().contentType(MediaType.APPLICATION_PDF));
		mockMvc.perform(get(other + "/enrollment-certificate/pdf").header("Authorization", token))
			.andExpect(status().isNotFound());

		String subject = JsonPath.read(mockMvc.perform(post(base + "/subjects").with(admin("can_subject_create"))
			.contentType(MediaType.APPLICATION_JSON).content("{\"subjects\":[{\"code\":\"MATHS-P\",\"name\":\"Mathématiques\"}]}"))
			.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$[0].id");
		String classroom = jdbc.queryForObject("SELECT CAST(classroom_id AS VARCHAR) FROM enrollments WHERE student_id = ?",
			String.class, UUID.fromString(studentId));
		jdbc.update("""
			INSERT INTO school_class_subjects (id, establishment_id, school_class_id, subject_id, created_at, updated_at)
			VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)""", UUID.randomUUID(), establishment.id(),
			UUID.fromString(classId), UUID.fromString(subject));
		jdbc.update("""
			INSERT INTO timetable_entries (id, establishment_id, academic_year_id, school_class_id, classroom_id, subject_id,
				day_of_week, start_time, end_time, valid_from, valid_until, enabled, created_by, updated_by, created_at, updated_at)
			VALUES (?, ?, ?, ?, ?, ?, 'MONDAY', '08:00', '09:00', '2026-01-01', '2026-12-31', TRUE, 'test', 'test',
				CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)""", UUID.randomUUID(), establishment.id(), UUID.fromString(yearId),
			UUID.fromString(classId), UUID.fromString(classroom), UUID.fromString(subject));
		mockMvc.perform(get(child + "/timetable?date=2026-02-12").header("Authorization", token))
			.andExpect(status().isOk()).andExpect(jsonPath("$.startsOn").value("2026-02-09"))
			.andExpect(jsonPath("$.classroomName").value("Portal Class A")).andExpect(jsonPath("$.days", hasSize(7)))
			.andExpect(jsonPath("$.days[0].lessons[0].subjectName").value("Mathématiques"))
			.andExpect(jsonPath("$.days[0].lessons[0].startTime").value("08:00:00"));
		mockMvc.perform(get(child + "/timetable").header("Authorization", token)).andExpect(status().isOk());
		mockMvc.perform(get(child + "/timetable?date=2030-02-12").header("Authorization", token)).andExpect(status().isBadRequest());
		mockMvc.perform(get(other + "/timetable").header("Authorization", token)).andExpect(status().isNotFound());
		mockMvc.perform(get(child + "/timetable")).andExpect(status().isUnauthorized());

		jdbc.update("INSERT INTO establishment_modules (establishment_id, module, enabled, updated_by, updated_at) "
			+ "VALUES (?, 'TIMETABLE', FALSE, 'test', CURRENT_TIMESTAMP)", establishment.id());
		mockMvc.perform(get(child + "/timetable").header("Authorization", token)).andExpect(status().isForbidden());
	}

	private String pay(String base, String yearId, String studentId) throws Exception {
		String student = base + "/school-years/" + yearId + "/students/" + studentId + "/tuition-fees";
		String charge = JsonPath.read(mockMvc.perform(get(student).with(admin("can_tuition_read"))).andReturn()
			.getResponse().getContentAsString(), "$[0].id");
		return JsonPath.read(mockMvc.perform(post(student + "/" + charge + "/payments").with(admin("can_payment_record"))
			.contentType(MediaType.APPLICATION_JSON).content("{\"amount\":25,\"paymentMethodCode\":\"CASH\"}"))
			.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
	}

	@Test
	void aCancelledEnrollmentClosesTheClassContentButKeepsFinancialAndAttendanceHistory() throws Exception {
		var world = new com.galactique.gestionecole.support.SchoolWorld(context);
		var school = world.school();
		UUID child = world.student(school);
		var parent = world.guardian(child);
		String staff = school.yearUrl() + "/classes/" + school.classId() + "/learning-content";
		String contentId = JsonPath.read(world.send(post(staff), "admin-tech", "{\"type\":\"LESSON\",\"title\":\"Fractions\",\"subjectId\":\""
			+ school.subjectId() + "\"}", "can_learning_content_create").andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
		String attachmentId = JsonPath.read(mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
			.multipart(staff + "/" + contentId + "/attachments")
			.file(new org.springframework.mock.web.MockMultipartFile("file", "cours.txt", "text/plain", "Cours".getBytes()))
			.with(admin("can_learning_content_update"))).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
		world.send(post(staff + "/" + contentId + "/publish"), "admin-tech", null, "can_learning_content_publish").andExpect(status().isOk());

		String portal = school.url() + "/guardians/me/children/" + child + "/school-years/" + school.yearId();
		String learning = portal + "/learning-content";
		List<String> learningUrls = List.of(learning, learning + "/" + contentId, learning + "/" + contentId + "/attachments",
			learning + "/" + contentId + "/attachments/" + attachmentId);
		for (String url : learningUrls) {
			world.send(get(url), parent.email(), null, "can_guardian_read_children").andExpect(status().isOk());
		}
		var enrollments = world.bean(com.galactique.gestionecole.enrollments.domain.EnrollmentRepository.class);
		enrollments.cancel(enrollments.findByEstablishmentIdAndAcademicYearIdAndStudentId(school.id(), school.yearId(), child).orElseThrow(),
			java.time.Instant.now(), "admin-tech", "Départ");

		String unenrolled = world.send(get(learning.replace(school.yearId().toString(), UUID.randomUUID().toString())), parent.email(), null,
			"can_guardian_read_children").andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
		for (String url : learningUrls) {
			String refused = world.send(get(url), parent.email(), null, "can_guardian_read_children").andExpect(status().isNotFound())
				.andReturn().getResponse().getContentAsString();
			org.junit.jupiter.api.Assertions.assertEquals(JsonPath.<String>read(unenrolled, "$.detail"), JsonPath.<String>read(refused, "$.detail"));
		}
		for (String url : List.of("/summary", "/tuition-fees", "/attendance?from=2026-02-01&to=2026-02-28")) {
			world.send(get(portal + url), parent.email(), null, "can_guardian_read_children").andExpect(status().isOk());
		}
		world.enroll(school, child, school.classId());
		world.send(get(learning), parent.email(), null, "can_guardian_read_children").andExpect(status().isOk())
			.andExpect(jsonPath("$.contents", hasSize(1)));
	}

	@Test
	void guardianListsAllActiveYearsOfTheirChildsSchoolUsingTheExistingEndpoint() throws Exception {
		Establishment school = createEstablishment();
		String base = "/api/v1/establishments/" + school.id();
		String studentId = createStudent(base, "School years child");
		String previousYearId = createAcademicYear(base, 2025);
		String currentYearId = createAcademicYear(base, 2026);
		String archivedYearId = createAcademicYear(base, 2024);
		String nextYearId = createAcademicYear(base, 2027);
		mockMvc.perform(delete(base + "/school-years/" + archivedYearId)
			.with(admin("can_academic_year_delete"))).andExpect(status().isNoContent());
		Establishment otherSchool = createEstablishment();
		String otherBase = "/api/v1/establishments/" + otherSchool.id();
		String otherChildId = createStudent(otherBase, "Other school child");
		String otherYearId = createAcademicYear(otherBase, 2028);

		String email = "school-years-" + UUID.randomUUID() + "@example.org";
		String guardianId = linkGuardian(school, studentId, email);
		String parentToken = acceptGuardianInvitationAndLogin(email);
		String url = schoolYearsUrl(school.id().toString());
		mockMvc.perform(get(url).header("Authorization", bearer(parentToken)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$", hasSize(3)))
			.andExpect(jsonPath("$[*].id", contains(nextYearId, currentYearId, previousYearId)))
			.andExpect(jsonPath("$[0].establishmentId").value(school.id().toString()))
			.andExpect(jsonPath("$[0].name").value("2027-2028"))
			.andExpect(jsonPath("$[0].startsOn").value("2027-01-01"))
			.andExpect(jsonPath("$[0].endsOn").value("2027-12-31"))
			.andExpect(jsonPath("$[0].enabled").value(true))
			.andExpect(jsonPath("$[0].createdAt").exists());
		for (String forbiddenSchoolId : List.of(otherSchool.id().toString(), UUID.randomUUID().toString())) {
			mockMvc.perform(get(schoolYearsUrl(forbiddenSchoolId)).header("Authorization", bearer(parentToken)))
				.andExpect(status().isForbidden());
		}
		mockMvc.perform(get(base + "/guardians/me/children/" + studentId + "/school-years")
			.header("Authorization", bearer(parentToken))).andExpect(status().isNotFound());
		linkGuardian(otherSchool, otherChildId, email);
		mockMvc.perform(get(schoolYearsUrl(otherSchool.id().toString()))
			.header("Authorization", bearer(parentToken)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$", hasSize(1)))
			.andExpect(jsonPath("$[0].id").value(otherYearId));
		mockMvc.perform(delete(base + "/students/" + studentId + "/guardians/" + guardianId)
			.with(admin("can_guardian_unlink"))).andExpect(status().isNoContent());
		mockMvc.perform(get(url).header("Authorization", bearer(parentToken)))
			.andExpect(status().isForbidden());
	}

	@Test
	void schoolYearsListGrantsNoManagementRightsAndRechecksLicenseAndChildStatus() throws Exception {
		Establishment school = createEstablishment();
		String base = "/api/v1/establishments/" + school.id();
		String studentId = createStudent(base, "Not yet enrolled child");
		String yearId = createAcademicYear(base);
		String email = "school-years-empty-" + UUID.randomUUID() + "@example.org";
		linkGuardian(school, studentId, email);
		String parentToken = acceptGuardianInvitationAndLogin(email);
		String url = schoolYearsUrl(school.id().toString());
		mockMvc.perform(get(url).header("Authorization", bearer(parentToken)))
			.andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)));
		mockMvc.perform(post(url).header("Authorization", bearer(parentToken))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"name\":\"2028-2029\",\"startsOn\":\"2028-09-01\",\"endsOn\":\"2029-06-30\"}"))
			.andExpect(status().isForbidden());
		mockMvc.perform(patch(url + "/" + yearId).header("Authorization", bearer(parentToken))
			.contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Changed\"}"))
			.andExpect(status().isForbidden());
		mockMvc.perform(delete(url + "/" + yearId).header("Authorization", bearer(parentToken)))
			.andExpect(status().isForbidden());
		mockMvc.perform(get(url + "/" + yearId).header("Authorization", bearer(parentToken)))
			.andExpect(status().isNotFound());
		mockMvc.perform(get(url + "/" + yearId + "/periods").header("Authorization", bearer(parentToken)))
			.andExpect(status().isForbidden());
		var license = licenseApplicationService.findLicenses(school.id(),
			new EmployeeActor("admin-tech")).getFirst();
		licenseApplicationService.suspend(school.id(), license.id(), "TEST_FIXTURE");
		mockMvc.perform(get(url).header("Authorization", bearer(parentToken)))
			.andExpect(status().isForbidden());
		licenseApplicationService.reactivate(school.id(), license.id(), "TEST_FIXTURE");
		mockMvc.perform(delete(base + "/students/" + studentId).with(admin("can_student_delete")))
			.andExpect(status().isNoContent());
		mockMvc.perform(get(url).header("Authorization", bearer(parentToken)))
			.andExpect(status().isForbidden());
	}

	@Test
	void schoolYearsListRequiresAuthenticationAndGuardianPermission() throws Exception {
		String url = schoolYearsUrl(UUID.randomUUID().toString());
		mockMvc.perform(get(url)).andExpect(status().isUnauthorized());
		mockMvc.perform(get(url).with(user("staff@example.org")
			.authorities(new SimpleGrantedAuthority("STAFF_ACCESS"))))
			.andExpect(status().isForbidden());
		mockMvc.perform(get(schoolYearsUrl("invalid-uuid")).with(user("parent@example.org")
			.authorities(new SimpleGrantedAuthority("can_guardian_read_children"))))
			.andExpect(status().isBadRequest());
	}

	private String linkGuardian(Establishment establishment, String studentId, String email) throws Exception {
		MvcResult result = mockMvc.perform(post("/api/v1/establishments/" + establishment.id() + "/students/" + studentId + "/guardians")
			.with(admin("can_guardian_link"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"firstName\":\"Grace\",\"lastName\":\"Guardian\",\"email\":\"" + email + "\"}"))
			.andExpect(status().isCreated()).andReturn();
		return JsonPath.read(result.getResponse().getContentAsString(), "$.guardian.id");
	}

	private String createAttendanceWriterLogin(Establishment establishment) throws Exception {
		String email = "attendance-writer-" + UUID.randomUUID() + "@example.org";
		String roleCode = "ATTENDANCE_WRITE_" + UUID.randomUUID().toString().replace("-", "")
			.substring(0, 8).toUpperCase();
		EmployeeActor globalAdmin = new EmployeeActor("admin-tech");
		establishmentRoleApplicationService.createRole(establishment.id(), new CreateRoleCommand(roleCode,
			"Attendance Writer", null, List.of("can_attendance_write")), globalAdmin);
		var position = positionApplicationService.create(establishment.id(), "Attendance Writer",
			Set.of(roleCode), globalAdmin);
		Employee employee = employeeApplicationService.invite(new CreateEmployeeCommand(
			"Attendance", "Writer", email,
			position.id(), Set.of()), globalAdmin);
		ArgumentCaptor<String> token = ArgumentCaptor.forClass(String.class);
		org.mockito.Mockito.verify(employeeInvitationMailer).sendInvitation(org.mockito.ArgumentMatchers.eq(employee),
			token.capture(), org.mockito.ArgumentMatchers.eq(establishment.name()));
		employeeApplicationService.acceptInvitation(token.getValue(), "attendance-writer-password");
		return login(email, "attendance-writer-password");
	}

	private String acceptGuardianInvitationAndLogin(String email) throws Exception {
		org.mockito.ArgumentCaptor<MimeMessage> messageCaptor =
			org.mockito.ArgumentCaptor.forClass(MimeMessage.class);
		org.mockito.Mockito.verify(mailSender).send(messageCaptor.capture());
		Matcher matcher = INVITATION_TOKEN.matcher(MailMessages.text(messageCaptor.getValue()));
		if (!matcher.find()) {
			throw new AssertionError("Guardian invitation did not contain a token");
		}
		mockMvc.perform(post("/api/v1/guardians/invitations/accept")
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"token\":\"" + matcher.group(1) + "\",\"password\":\"" + PARENT_PASSWORD + "\"}"))
			.andExpect(status().isNoContent());
		return login(email, PARENT_PASSWORD);
	}

	private String login(String email, String password) throws Exception {
		MvcResult result = mockMvc.perform(post("/api/v1/login")
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"login\":\"" + email + "\",\"password\":\"" + password + "\"}"))
			.andExpect(status().isOk())
			.andReturn();
		return JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken");
	}

	private String createStudent(String base, String firstName) throws Exception {
		MvcResult result = mockMvc.perform(post(base + "/students")
			.with(admin("can_student_create"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"firstName\":\"" + firstName + "\",\"lastName\":\"Portal\"}"))
			.andExpect(status().isCreated()).andReturn();
		return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
	}

	private String createAcademicYear(String base) throws Exception {
		return createAcademicYear(base, 2026);
	}

	private String createAcademicYear(String base, int startsIn) throws Exception {
		MvcResult result = mockMvc.perform(post(base + "/school-years")
			.with(admin("can_academic_year_create"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"name\":\"" + startsIn + "-" + (startsIn + 1) + "\",\"startsOn\":\""
				+ startsIn + "-01-01\",\"endsOn\":\"" + startsIn + "-12-31\"}"))
			.andExpect(status().isCreated()).andReturn();
		return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
	}

	private String createClass(String base, String academicYearId) throws Exception {
		MvcResult result = mockMvc.perform(post(base + "/classes")
			.with(admin("can_school_class_create"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"code\":\"PORTAL\",\"name\":\"Portal Class\"}"))
			.andExpect(status().isCreated()).andReturn();
		String classId = JsonPath.read(result.getResponse().getContentAsString(), "$.id");
		mockMvc.perform(post(base + "/school-years/" + academicYearId + "/classes/" + classId + "/classrooms")
			.with(admin("can_school_class_create"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"code\":\"A\",\"name\":\"Portal Class A\",\"maxStudents\":40}"))
			.andExpect(status().isCreated());
		return classId;
	}

	private void createEnrollment(String base, String yearId, String studentId, String classId) throws Exception {
		mockMvc.perform(post(base + "/school-years/" + yearId + "/enrollments")
			.with(admin("can_enrollment_create"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"studentId\":\"" + studentId + "\",\"schoolClassId\":\"" + classId + "\"}"))
			.andExpect(status().isCreated());
	}

	private String createFeeType(String base) throws Exception {
		MvcResult result = mockMvc.perform(post(base + "/tuition-fee-types")
			.with(admin("can_tuition_fee_type_create"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"code\":\"PORTAL_FEE\",\"name\":\"Portal fee\"}"))
			.andExpect(status().isCreated()).andReturn();
		return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
	}

	private void configureCashPayment(String base) throws Exception {
		mockMvc.perform(put(base + "/payment-methods")
			.with(admin("can_payment_method_update"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"methods\":[{\"code\":\"CASH\",\"name\":\"Cash\"}]}"))
			.andExpect(status().isOk());
	}

	private String createTuitionFee(String base, String yearId, String feeTypeId, String schoolClassId,
		String name, String amount, String currency) throws Exception {
		return mockMvc.perform(post(base + "/school-years/" + yearId + "/tuition-fees")
			.with(admin("can_tuition_create"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"name\":\"" + name + "\",\"amount\":" + amount + ",\"currency\":\"" + currency
				+ "\",\"dueDate\":\"2026-03-31\",\"feeTypeId\":\"" + feeTypeId
				+ "\",\"schoolClassId\":\"" + schoolClassId + "\"}"))
			.andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString();
	}

	private Establishment createEstablishment() {
		Establishment establishment = establishmentRepository.save(
			"GCP-" + UUID.randomUUID().toString().substring(0, 8), "Guardian Portal School",
			Set.of(EstablishmentType.PRIMAIRE));
		licenseApplicationService.assign(establishment.id(),
			UUID.fromString("c51d6db7-309f-4e85-b884-000000000001"), null, null, "TEST_FIXTURE");
		return establishment;
	}

	private static String attendanceUrl(UUID establishmentId, String yearId, String classId, String date) {
		return "/api/v1/establishments/" + establishmentId + "/school-years/" + yearId
			+ "/classes/" + classId + "/attendance/" + date;
	}

	private static String schoolYearsUrl(String establishmentId) {
		return "/api/v1/establishments/" + establishmentId + "/school-years";
	}

	private static org.springframework.test.web.servlet.request.RequestPostProcessor admin(String permission) {
		return user("admin-tech").authorities(new SimpleGrantedAuthority("ADMIN_ACCESS"),
			new SimpleGrantedAuthority(permission));
	}

	private static String bearer(String token) {
		return "Bearer " + token;
	}
}
