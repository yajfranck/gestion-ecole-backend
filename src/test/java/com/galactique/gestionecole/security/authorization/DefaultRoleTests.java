package com.galactique.gestionecole.security.authorization;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;

import com.galactique.gestionecole.employees.domain.EmployeeRepository;
import com.galactique.gestionecole.positions.application.PositionApplicationService;
import com.galactique.gestionecole.security.application.AuthorizationResolver;
import com.galactique.gestionecole.security.application.CallerScopeService;
import com.galactique.gestionecole.security.domain.SecurityAccountProvisioner;
import com.galactique.gestionecole.security.domain.SecurityDirectoryRepository;
import com.galactique.gestionecole.support.SchoolWorld;
import com.galactique.gestionecole.tuition.application.CreateTuitionFeeCommand;
import com.galactique.gestionecole.tuition.application.TuitionApplicationService;
import com.galactique.gestionecole.tuition.domain.DefaultTuitionFeeType;
import com.galactique.gestionecole.tuition.domain.TuitionFeeTypeDraft;
import com.galactique.gestionecole.tuition.domain.TuitionRepository;
import com.jayway.jsonpath.JsonPath;

/** Droits livrés avec les rôles modèles : tout ajout ou retrait doit être voulu. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:default_role_tests;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("local")
class DefaultRoleTests {
	private static final Set<String> STAFF = Set.of("can_establishment_read", "can_employee_read_self",
		"can_communication_read_self", "can_user_change_password", "can_academic_year_read", "can_academic_period_read");
	@Autowired ApplicationContext context;
	@Autowired SecurityDirectoryRepository directory;
	private SchoolWorld world;

	@BeforeEach
	void setUp() { world = new SchoolWorld(context); }

	@Test
	void parentsReadOnlyTheirChildrenAndStaffKeepsPersonalAccess() {
		assertEquals(new TreeSet<>(Set.of("can_guardian_absence_write", "can_guardian_payment_write", "can_guardian_admission_read", "can_guardian_admission_write", "can_guardian_read_children", "can_communication_read_self",
			"can_establishment_read", "can_academic_year_read", "can_user_change_password")), permissions("PARENT"));
		assertEquals(new TreeSet<>(STAFF), permissions("STAFF"));
	}

	@Test
	void teachersCoverTheirClassesWithoutFinanceHealthOrAdministration() {
		Set<String> expected = new TreeSet<>(STAFF);
		expected.addAll(Set.of("can_timetable_read", "can_school_class_read", "can_subject_read", "can_class_subject_read",
			"can_student_read", "can_enrollment_read", "can_attendance_read", "can_attendance_write",
			"can_learning_content_read", "can_learning_content_create", "can_learning_content_update"));
		expected.addAll(Set.of("can_learning_content_publish", "can_learning_content_archive", "can_remote_session_read",
			"can_remote_session_create", "can_remote_session_update", "can_remote_session_cancel",
			"can_remote_session_attendance_write", "can_grade_read", "can_grade_write"));
		assertEquals(expected, permissions("TEACHER"));
	}

	@Test
	void aPositionGivesTheTeacherRoleInItsOwnSchoolOnly() throws Exception {
		var school = world.school();
		var other = world.school();
		world.student(school);
		String email = "teacher-" + UUID.randomUUID() + "@example.org";
		UUID account = world.bean(SecurityAccountProvisioner.class).createEmployeeAccount(email, "test-password-21", Set.of("STAFF", "TEACHER"));
		var position = world.bean(PositionApplicationService.class).create(school.id(), "Enseignant", Set.of("STAFF", "TEACHER"), SchoolWorld.PLATFORM);
		var employees = world.bean(EmployeeRepository.class);
		employees.attachUserAccount(employees.save("T-1", "Emma", "Prof", email, position.id(), Set.of()).id(), account);
		var caller = world.bean(CallerScopeService.class).requireAccount(email);
		String[] granted = world.bean(AuthorizationResolver.class).resolve(caller, school.id()).toArray(String[]::new);

		assertEquals(permissions("TEACHER"), new TreeSet<>(Set.of(granted)));
		assertEquals(Set.of(), world.bean(AuthorizationResolver.class).resolve(caller, other.id()));
		String roster = school.yearUrl() + "/classes/" + school.classId() + "/students";
		world.send(get(roster), email, null, granted).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
		world.send(get(school.yearUrl() + "/remote-sessions"), email, null, granted).andExpect(status().isOk());
		world.send(get(school.yearUrl() + "/payments"), email, null, granted).andExpect(status().isForbidden());
		world.send(get(school.url() + "/employees"), email, null, granted).andExpect(status().isForbidden());
		world.send(put(school.url() + "/roles/TEACHER"), email, "{\"name\":\"X\",\"enabled\":true,\"permissionCodes\":[]}", granted)
			.andExpect(status().isForbidden());
		world.send(get(other.yearUrl() + "/classes/" + other.classId() + "/students"), email, null, granted).andExpect(status().is4xxClientError());
	}

	@Test
	void cashiersCollectWithoutDerogationRefundOrConfiguration() {
		Set<String> expected = new TreeSet<>(STAFF);
		expected.addAll(Set.of("can_school_class_read", "can_student_read", "can_enrollment_read", "can_tuition_fee_type_read",
			"can_tuition_read", "can_tuition_outstanding_read", "can_payment_schedule_read", "can_payment_record",
			"can_payment_receipt_read", "can_payment_plan_read"));
		// Le reste passe par une demande que la caisse ne peut pas valider elle-même.
		expected.addAll(Set.of("can_payment_change_create", "can_payment_change_read", "can_payment_closing_create"));
		assertEquals(expected, permissions("CASHIER"));
	}

	@Test
	void aPositionGivesTheCashierRoleInItsOwnSchoolOnly() throws Exception {
		var school = world.school();
		var other = world.school();
		UUID student = world.student(school);
		var tuition = world.bean(TuitionApplicationService.class);
		tuition.replacePaymentMethods(school.id(), List.of(new TuitionApplicationService.PaymentMethodInput("CASH", "Espèces")), SchoolWorld.PLATFORM);
		var type = DefaultTuitionFeeType.TUITION;
		UUID feeType = world.bean(TuitionRepository.class).saveFeeType(new TuitionFeeTypeDraft(school.id(), type.code(), type.label(), true)).id();
		UUID fee = tuition.createFee(school.id(), school.yearId(), new CreateTuitionFeeCommand("Scolarité", new BigDecimal("1000"), "XAF",
			LocalDate.of(2039, 6, 30), feeType, null, null, null), SchoolWorld.PLATFORM).fee().id();
		String email = "cashier-" + UUID.randomUUID() + "@example.org";
		UUID account = world.bean(SecurityAccountProvisioner.class).createEmployeeAccount(email, "test-password-21", Set.of("STAFF", "CASHIER"));
		var position = world.bean(PositionApplicationService.class).create(school.id(), "Caissier", Set.of("STAFF", "CASHIER"), SchoolWorld.PLATFORM);
		var employees = world.bean(EmployeeRepository.class);
		employees.attachUserAccount(employees.save("C-1", "Emma", "Caisse", email, position.id(), Set.of()).id(), account);
		var caller = world.bean(CallerScopeService.class).requireAccount(email);
		String[] granted = world.bean(AuthorizationResolver.class).resolve(caller, school.id()).toArray(String[]::new);

		assertEquals(permissions("CASHIER"), new TreeSet<>(Set.of(granted)));
		assertEquals(Set.of(), world.bean(AuthorizationResolver.class).resolve(caller, other.id()));
		world.send(get(school.yearUrl() + "/fee-collections/form").param("feeTypeId", feeType.toString()).param("studentId", student.toString()),
			email, null, granted).andExpect(status().isOk());
		String body = "{\"studentId\":\"" + student + "\",\"feeTypeId\":\"" + feeType + "\",\"feeId\":\"" + fee
			+ "\",\"amount\":400,\"paymentMethodCode\":\"CASH\"";
		String collected = world.send(post(school.yearUrl() + "/fee-collections").header("Idempotency-Key", "cashier-1"), email, body + "}", granted)
			.andExpect(status().isCreated()).andExpect(jsonPath("$.balance").value(600)).andReturn().getResponse().getContentAsString();
		String payment = JsonPath.read(collected, "$.payment.id");
		world.send(get(school.yearUrl() + "/payments/" + payment + "/receipt"), email, null, granted).andExpect(status().isOk());
		world.send(post(school.yearUrl() + "/fee-collections").header("Idempotency-Key", "cashier-2"), email,
			body + ",\"derogationReason\":\"Accord\"}", granted).andExpect(status().isForbidden());
		world.send(get(school.url() + "/employees"), email, null, granted).andExpect(status().isForbidden());
		world.send(post(other.yearUrl() + "/fee-collections").header("Idempotency-Key", "cashier-3"), email, body + "}", granted)
			.andExpect(status().is4xxClientError());
	}

	private Set<String> permissions(String code) {
		return directory.findRoleByCode(code).orElseThrow().permissions().stream().map(permission -> permission.code())
			.collect(Collectors.toCollection(TreeSet::new));
	}
}
