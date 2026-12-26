package com.galactique.gestionecole.support;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;

import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.employees.domain.EmployeeRepository;
import com.galactique.gestionecole.enrollments.domain.EnrollmentRepository;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.guardians.domain.GuardianRepository;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.positions.domain.PositionRepository;
import com.galactique.gestionecole.schoolclasses.application.CreateSchoolClassCommand;
import com.galactique.gestionecole.schoolclasses.application.CreateSubjectCommand;
import com.galactique.gestionecole.schoolclasses.application.SchoolCatalogApplicationService;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYearRepository;
import com.galactique.gestionecole.security.domain.SecurityAccountProvisioner;
import com.galactique.gestionecole.students.domain.StudentRepository;

/** Données d'école partagées par les tests d'intégration, créées sans passer par les écrans d'invitation. */
public final class SchoolWorld {
	public static final EmployeeActor PLATFORM = new EmployeeActor("admin-tech");

	public record School(UUID id, UUID yearId, UUID classId, UUID subjectId) {
		public String url() {
			return "/api/v1/establishments/" + id;
		}

		public String yearUrl() {
			return url() + "/school-years/" + yearId;
		}
	}

	public record Person(UUID id, String email) {
	}

	/** Horloge fixe que le test avance lui-même. */
	public static final class MutableClock extends Clock {
		private volatile Instant instant = LocalDate.now(ZoneOffset.UTC).plusDays(1).atTime(12, 0).toInstant(ZoneOffset.UTC);

		public LocalDate today() {
			return LocalDate.ofInstant(instant, ZoneOffset.UTC);
		}

		public void moveTo(LocalDate date) {
			instant = date.atTime(12, 0).toInstant(ZoneOffset.UTC);
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return Clock.fixed(instant, zone);
		}

		@Override
		public Instant instant() {
			return instant;
		}
	}

	private final ApplicationContext context;

	public SchoolWorld(ApplicationContext context) {
		this.context = context;
	}

	public School school() {
		return school(LocalDate.of(2020, 9, 1), LocalDate.of(2040, 6, 30));
	}

	public School school(LocalDate startsOn, LocalDate endsOn) {
		UUID id = LicensedEstablishmentFixture.create(bean(EstablishmentRepository.class),
			bean(LicenseApplicationService.class), "SW-" + suffix(), "School " + suffix()).id();
		UUID year = bean(AcademicYearRepository.class).save(id, "Year", startsOn, endsOn).id();
		var catalog = bean(SchoolCatalogApplicationService.class);
		UUID schoolClass = catalog.createClass(id, new CreateSchoolClassCommand("6", "Sixième", null), PLATFORM).id();
		catalog.createClassroom(id, year, schoolClass, "A", "A", 60, PLATFORM);
		UUID subject = catalog.createSubject(id, new CreateSubjectCommand("MATH", "Mathématiques"), PLATFORM).id();
		catalog.assignSubject(id, year, schoolClass, subject, PLATFORM);
		return new School(id, year, schoolClass, subject);
	}

	public UUID schoolClass(School school, String code) {
		return bean(SchoolCatalogApplicationService.class).createClass(school.id(),
			new CreateSchoolClassCommand(code, "Classe " + code, null), PLATFORM).id();
	}

	public Person employee(School school) {
		String email = "staff-" + UUID.randomUUID() + "@example.org";
		UUID account = bean(SecurityAccountProvisioner.class).createEmployeeAccount(email, "test-password-21", Set.of("STAFF"));
		return employee(school, email, account);
	}

	public Person employee(School school, String email, UUID account) {
		var position = bean(PositionRepository.class).save(school.id(), "Poste " + suffix(), Set.of("STAFF"));
		var employees = bean(EmployeeRepository.class);
		UUID id = employees.save("E-" + suffix(), "Emma", "Ployee", email, position.id(), Set.of()).id();
		employees.attachUserAccount(id, account);
		return new Person(id, email);
	}

	public UUID student(School school) {
		UUID id = bean(StudentRepository.class).save(school.id(), "Eleve", "Test " + suffix()).id();
		enroll(school, id, school.classId());
		return id;
	}

	public void enroll(School school, UUID studentId, UUID classId) {
		bean(EnrollmentRepository.class).save(school.id(), studentId, school.yearId(), classId, null, false, "admin-tech");
	}

	public Person guardian(UUID... studentIds) {
		String email = "parent-" + UUID.randomUUID() + "@example.org";
		return guardian(email, bean(SecurityAccountProvisioner.class)
			.createEmployeeAccount(email, "test-password-21", Set.of("STAFF")), studentIds);
	}

	public Person guardian(String email, UUID account, UUID... studentIds) {
		var guardians = bean(GuardianRepository.class);
		UUID id = guardians.save("Paul", "Parent", email).id();
		guardians.attachUserAccount(id, account);
		for (UUID studentId : studentIds) {
			guardians.link(id, studentId);
		}
		return new Person(id, email);
	}

	public ResultActions send(MockHttpServletRequestBuilder request, String username, String json, String... permissions)
		throws Exception {
		request.with(user(username).authorities(Arrays.stream(permissions).map(SimpleGrantedAuthority::new).toList()));
		if (json != null) {
			request.contentType(MediaType.APPLICATION_JSON).content(json);
		}
		return bean(MockMvc.class).perform(request);
	}

	public <T> T bean(Class<T> type) {
		return context.getBean(type);
	}

	private static String suffix() {
		return UUID.randomUUID().toString().substring(0, 8);
	}
}
