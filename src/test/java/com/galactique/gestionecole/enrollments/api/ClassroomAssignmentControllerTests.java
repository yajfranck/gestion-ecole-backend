package com.galactique.gestionecole.enrollments.api;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.enrollments.application.EnrollmentApplicationService;
import com.galactique.gestionecole.enrollments.domain.EnrollmentRepository;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.schoolclasses.application.CreateSchoolClassCommand;
import com.galactique.gestionecole.schoolclasses.application.SchoolCatalogApplicationService;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYearRepository;
import com.galactique.gestionecole.students.domain.StudentRepository;
import com.galactique.gestionecole.support.LicensedEstablishmentFixture;
import com.galactique.gestionecole.tuition.application.CreateTuitionFeeCommand;
import com.galactique.gestionecole.tuition.application.PaymentOrderService;
import com.galactique.gestionecole.tuition.application.TuitionApplicationService;
import com.galactique.gestionecole.tuition.domain.TuitionRepository;

import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {
	"spring.datasource.url=jdbc:h2:mem:classroom_assignment_tests;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
@ActiveProfiles("local")
class ClassroomAssignmentControllerTests {
	private static final EmployeeActor ACTOR = new EmployeeActor("admin-tech");

	@Autowired MockMvc mvc;
	@Autowired ObjectMapper json;
	@Autowired EstablishmentRepository schools;
	@Autowired LicenseApplicationService licenses;
	@Autowired AcademicYearRepository years;
	@Autowired StudentRepository students;
	@Autowired SchoolCatalogApplicationService catalog;
	@Autowired EnrollmentApplicationService enrollmentService;
	@Autowired EnrollmentRepository enrollments;
	@Autowired TuitionApplicationService tuition;
	@Autowired TuitionRepository fees;
	@Autowired PaymentOrderService paymentOrder;

	private record Fixture(UUID school, UUID year, UUID schoolClass, UUID roomA, UUID roomB, UUID otherClass,
		UUID otherRoom) {
		String yearUrl() { return "/api/v1/establishments/" + school + "/school-years/" + year; }
		String candidatesUrl() { return yearUrl() + "/classes/" + schoolClass + "/classroom-assignment-candidates"; }
		String assignUrl(UUID room) { return yearUrl() + "/classes/" + schoolClass + "/classrooms/" + room + "/students"; }
	}

	private Fixture fixture(int roomACapacity) {
		var school = LicensedEstablishmentFixture.create(schools, licenses,
			"ASG-" + UUID.randomUUID().toString().substring(0, 8), "Assignment School");
		var year = years.save(school.id(), "2026-27", LocalDate.of(2026, 1, 1), LocalDate.of(2027, 12, 31));
		var sixth = catalog.createClass(school.id(), new CreateSchoolClassCommand("6E", "Sixième", null), ACTOR);
		var roomA = catalog.createClassroom(school.id(), year.id(), sixth.id(), "A", "Sixième A", roomACapacity, ACTOR);
		var roomB = catalog.createClassroom(school.id(), year.id(), sixth.id(), "B", "Sixième B", 30, ACTOR);
		var fifth = catalog.createClass(school.id(), new CreateSchoolClassCommand("5E", "Cinquième", null), ACTOR);
		var fifthRoom = catalog.createClassroom(school.id(), year.id(), fifth.id(), "A", "Cinquième A", 30, ACTOR);
		return new Fixture(school.id(), year.id(), sixth.id(), roomA.id(), roomB.id(), fifth.id(), fifthRoom.id());
	}

	private UUID student(Fixture f, String firstName, String lastName) {
		return students.save(f.school(), firstName, lastName).id();
	}

	private UUID enroll(Fixture f, UUID student, UUID schoolClass, UUID room) {
		return enrollmentService.createImported(f.school(), f.year(), student, schoolClass, room, null, ACTOR).id();
	}

	private ResultActions assign(Fixture f, UUID room, RequestPostProcessor caller, UUID... studentIds) throws Exception {
		return mvc.perform(put(f.assignUrl(room)).with(caller).contentType(MediaType.APPLICATION_JSON)
			.content(json.writeValueAsString(Map.of("studentIds", Arrays.asList(studentIds)))));
	}

	private UUID classroomOf(Fixture f, UUID enrollmentId) {
		return enrollments.findById(f.school(), f.year(), enrollmentId).orElseThrow().classroomId();
	}

	private static RequestPostProcessor caller(String... permissions) {
		var authorities = new java.util.ArrayList<SimpleGrantedAuthority>();
		authorities.add(new SimpleGrantedAuthority("ADMIN_ACCESS"));
		for (String permission : permissions) {
			authorities.add(new SimpleGrantedAuthority(permission));
		}
		return user("admin-tech").authorities(authorities);
	}

	@Test
	void attachesUnassignedAndMovedStudentsAndReportsSeats() throws Exception {
		var f = fixture(3);
		UUID ada = student(f, "Ada", "Lovelace");
		UUID emmy = student(f, "Emmy", "Noether");
		UUID alan = student(f, "Alan", "Turing");
		UUID adaEnrollment = enroll(f, ada, f.schoolClass(), null);
		UUID emmyEnrollment = enroll(f, emmy, f.schoolClass(), f.roomB());
		enroll(f, alan, f.schoolClass(), f.roomA());

		mvc.perform(get("/api/v1/establishments/" + f.school() + "/classes/" + f.schoolClass())
				.param("academicYearId", f.year().toString()).with(caller("can_school_class_read")))
			.andExpect(status().isOk()).andExpect(jsonPath("$.unassignedStudentCount").value(1));

		mvc.perform(get(f.candidatesUrl()).with(caller("can_enrollment_read")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalElements").value(3))
			.andExpect(jsonPath("$.content[0].lastName").value("Lovelace"))
			.andExpect(jsonPath("$.content[0].currentClassroomId").value(nullValue()))
			.andExpect(jsonPath("$.content[0].eligible").value(true))
			.andExpect(jsonPath("$.content[0].paymentEligibility").value(nullValue()))
			.andExpect(jsonPath("$.content[1].currentClassroomName").value("Sixième B"));
		mvc.perform(get(f.candidatesUrl()).param("withoutClassroomOnly", "true").with(caller("can_enrollment_read")))
			.andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(1)))
			.andExpect(jsonPath("$.content[0].studentId").value(ada.toString()));
		mvc.perform(get(f.candidatesUrl()).param("search", "noether").param("size", "1")
				.with(caller("can_enrollment_read")))
			.andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
			.andExpect(jsonPath("$.content[0].studentId").value(emmy.toString()));

		assign(f, f.roomA(), caller("can_enrollment_update"), ada, emmy, alan)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.assignedCount").value(2))
			.andExpect(jsonPath("$.unchangedCount").value(1))
			.andExpect(jsonPath("$.occupiedSeats").value(3))
			.andExpect(jsonPath("$.remainingSeats").value(0))
			.andExpect(jsonPath("$.assignments[0].previousClassroomId").value(nullValue()))
			.andExpect(jsonPath("$.assignments[1].previousClassroomId").value(f.roomB().toString()))
			.andExpect(jsonPath("$.assignments[2].status").value("UNCHANGED"));
		assertEquals(f.roomA(), classroomOf(f, adaEnrollment));
		assertEquals(f.roomA(), classroomOf(f, emmyEnrollment));

		mvc.perform(get(f.yearUrl() + "/classes/" + f.schoolClass() + "/classrooms").with(caller("can_school_class_read")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[0].name").value("Sixième A"))
			.andExpect(jsonPath("$[0].occupiedSeats").value(3))
			.andExpect(jsonPath("$[0].remainingSeats").value(0))
			.andExpect(jsonPath("$[1].occupiedSeats").value(0))
			.andExpect(jsonPath("$[1].remainingSeats").value(30));

		// Rejouer la même requête produit le même état sans consommer de place.
		assign(f, f.roomA(), caller("can_enrollment_update"), ada, emmy, alan)
			.andExpect(status().isOk()).andExpect(jsonPath("$.assignedCount").value(0))
			.andExpect(jsonPath("$.unchangedCount").value(3));
	}

	@Test
	void rejectsWholeBatchWhenCapacityIsExceeded() throws Exception {
		var f = fixture(1);
		UUID ada = student(f, "Ada", "Lovelace");
		UUID emmy = student(f, "Emmy", "Noether");
		UUID adaEnrollment = enroll(f, ada, f.schoolClass(), null);
		UUID emmyEnrollment = enroll(f, emmy, f.schoolClass(), null);

		assign(f, f.roomA(), caller("can_enrollment_update"), ada, emmy)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("CLASSROOM_CAPACITY_EXCEEDED"))
			.andExpect(jsonPath("$.remainingSeats").value(1))
			.andExpect(jsonPath("$.requestedCount").value(2));
		assertNull(classroomOf(f, adaEnrollment));
		assertNull(classroomOf(f, emmyEnrollment));
	}

	@Test
	void refusesStudentsNotEnrolledInTheClassAndExplainsThemOnRead() throws Exception {
		var f = fixture(30);
		UUID ada = student(f, "Ada", "Lovelace");
		UUID grace = student(f, "Grace", "Hopper");
		UUID barbara = student(f, "Barbara", "Liskov");
		UUID adaEnrollment = enroll(f, ada, f.schoolClass(), null);
		enroll(f, grace, f.otherClass(), f.otherRoom());

		mvc.perform(get(f.candidatesUrl()).param("studentId", ada.toString(), grace.toString(), barbara.toString())
				.with(caller("can_enrollment_read")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalElements").value(3))
			.andExpect(jsonPath("$.content[0].lastName").value("Hopper"))
			.andExpect(jsonPath("$.content[0].ineligibilityCode").value("ENROLLED_IN_OTHER_CLASS"))
			.andExpect(jsonPath("$.content[0].enrolledClassName").value("Cinquième"))
			.andExpect(jsonPath("$.content[1].lastName").value("Liskov"))
			.andExpect(jsonPath("$.content[1].ineligibilityCode").value("NOT_ENROLLED_IN_CLASS"))
			.andExpect(jsonPath("$.content[2].eligible").value(true));

		assign(f, f.roomA(), caller("can_enrollment_update"), ada, barbara)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("NOT_ENROLLED_IN_CLASS"))
			.andExpect(jsonPath("$.studentIds[0]").value(barbara.toString()));
		assign(f, f.roomA(), caller("can_enrollment_update"), ada, grace)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("ENROLLED_IN_OTHER_CLASS"))
			.andExpect(jsonPath("$.studentIds[0]").value(grace.toString()));
		assertNull(classroomOf(f, adaEnrollment));
	}

	@Test
	void blockingUnpaidFeePreventsAssignmentAndHidesDetailsWithoutTuitionRead() throws Exception {
		var f = fixture(30);
		UUID ada = student(f, "Ada", "Lovelace");
		UUID adaEnrollment = enroll(f, ada, f.schoolClass(), null);
		var type = tuition.createFeeType(f.school(), "UNIFORM", "Tenue", ACTOR);
		tuition.replacePaymentMethods(f.school(),
			List.of(new TuitionApplicationService.PaymentMethodInput("CASH", "Espèces")), ACTOR);
		var fee = tuition.createFee(f.school(), f.year(), new CreateTuitionFeeCommand("Tenue",
			new BigDecimal("50000"), "XAF", LocalDate.of(2026, 1, 1), type.id(), null, null, null), ACTOR).fee();
		// Le frais d'année s'applique aux inscrits existants : la créance naît à sa création.
		var charge = fees.findChargesForStudentAndYear(f.school(), ada, f.year()).stream()
			.filter(candidate -> candidate.feeId().equals(fee.id())).findFirst().orElseThrow();

		// Ordre de paiement désactivé (défaut) : la créance due ne bloque pas.
		mvc.perform(get(f.candidatesUrl()).with(caller("can_enrollment_read", "can_tuition_read")))
			.andExpect(status().isOk()).andExpect(jsonPath("$.content[0].eligible").value(true))
			.andExpect(jsonPath("$.content[0].paymentEligibility.enabled").value(false));

		mvc.perform(put("/api/v1/establishments/" + f.school() + "/tuition-fee-types/payment-order")
				.with(caller("can_tuition_fee_type_update")).contentType(MediaType.APPLICATION_JSON)
				.content(json.writeValueAsString(Map.of("enabled", true, "mode", "FULL_PAYMENT",
					"version", paymentOrder.configuration(f.school()).version(),
					"feeTypes", List.of(Map.of("feeTypeId", type.id(), "blocking", true))))))
			.andExpect(status().isOk());

		mvc.perform(get(f.candidatesUrl()).with(caller("can_enrollment_read", "can_tuition_read")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.content[0].eligible").value(false))
			.andExpect(jsonPath("$.content[0].ineligibilityCode").value("BLOCKING_FEE_UNPAID"))
			.andExpect(jsonPath("$.content[0].paymentEligibility.blocked").value(true))
			.andExpect(jsonPath("$.content[0].paymentEligibility.blockingFees[0].remainingDue").value(50000));

		assign(f, f.roomA(), caller("can_enrollment_update", "can_tuition_read"), ada)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("ASSIGNMENT_BLOCKING_FEE_UNPAID"))
			.andExpect(jsonPath("$.students[0].studentId").value(ada.toString()))
			.andExpect(jsonPath("$.students[0].blockingFees[0].chargeId").value(charge.id().toString()));
		assign(f, f.roomA(), caller("can_enrollment_update"), ada)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.students[0].blockingFees").value(nullValue()));
		assertNull(classroomOf(f, adaEnrollment));
	}

	@Test
	void enforcesPermissionsScopeAndValidation() throws Exception {
		var f = fixture(30);
		var other = fixture(30);
		UUID ada = student(f, "Ada", "Lovelace");
		UUID foreign = student(other, "Marie", "Curie");
		enroll(f, ada, f.schoolClass(), null);
		enroll(other, foreign, other.schoolClass(), null);

		assign(f, f.roomA(), caller("can_enrollment_read"), ada).andExpect(status().isForbidden());
		mvc.perform(get(f.candidatesUrl()).with(caller("can_enrollment_update"))).andExpect(status().isForbidden());

		// Salle, élève ou classe d'un autre établissement : introuvables dans ce périmètre.
		assign(f, other.roomA(), caller("can_enrollment_update"), ada).andExpect(status().isNotFound());
		assign(f, f.roomA(), caller("can_enrollment_update"), foreign).andExpect(status().isNotFound());
		mvc.perform(get(f.yearUrl() + "/classes/" + other.schoolClass() + "/classroom-assignment-candidates")
			.with(caller("can_enrollment_read"))).andExpect(status().isNotFound());
		mvc.perform(get(f.candidatesUrl()).param("studentId", foreign.toString()).with(caller("can_enrollment_read")))
			.andExpect(status().isNotFound());
		// Salle d'une autre classe du même établissement.
		assign(f, f.otherRoom(), caller("can_enrollment_update"), ada).andExpect(status().isNotFound());

		assign(f, f.roomA(), caller("can_enrollment_update"), ada, ada).andExpect(status().isBadRequest());
		assign(f, f.roomA(), caller("can_enrollment_update")).andExpect(status().isBadRequest());
		mvc.perform(get(f.candidatesUrl()).param("size", "101").with(caller("can_enrollment_read")))
			.andExpect(status().isBadRequest());
	}
}
