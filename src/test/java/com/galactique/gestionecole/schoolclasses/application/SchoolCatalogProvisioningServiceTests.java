package com.galactique.gestionecole.schoolclasses.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import com.galactique.gestionecole.establishments.domain.Establishment;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.establishments.domain.EstablishmentType;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.schoolclasses.domain.ClassSubjectRepository;
import com.galactique.gestionecole.schoolclasses.domain.SchoolClass;
import com.galactique.gestionecole.schoolclasses.domain.SchoolClassRepository;
import com.galactique.gestionecole.schoolclasses.domain.Subject;
import com.galactique.gestionecole.schoolclasses.domain.SubjectRepository;
import com.galactique.gestionecole.support.LicensedEstablishmentFixture;

@SpringBootTest
@ActiveProfiles("local")
class SchoolCatalogProvisioningServiceTests {
	@Autowired private SchoolCatalogProvisioningService provisioning;
	@Autowired private EstablishmentRepository establishments;
	@Autowired private LicenseApplicationService licenses;
	@Autowired private SchoolClassRepository classes;
	@Autowired private SubjectRepository subjects;
	@Autowired private ClassSubjectRepository assignments;

	@ParameterizedTest
	@EnumSource(value = EstablishmentType.class, names = {"COLLEGE", "LYCEE"})
	void seedsTheSameClassesAndSubjectsForCollegeAndLycee(EstablishmentType type) {
		UUID school = school(Set.of(type));

		provisioning.provision(school, Set.of(type));

		assertEquals(List.of("1ERE", "2NDE", "3EME", "4EME", "5EME", "6EME", "TLE"), codes(classes.findAllByEstablishmentId(school)));
		assertTrue(subjectCodes(school).containsAll(List.of("FRANCAIS", "ANGLAIS", "MATHS", "SVT", "ECM")));
		SchoolClass sixieme = classes.findAllByEstablishmentId(school).stream()
			.filter(c -> c.code().equals("6EME")).findFirst().orElseThrow();
		assertEquals(10, assignments.findAllByEstablishmentIdAndClassId(school, sixieme.id()).size());
		SchoolClass terminale = classes.findAllByEstablishmentId(school).stream()
			.filter(c -> c.code().equals("TLE")).findFirst().orElseThrow();
		assertEquals(12, assignments.findAllByEstablishmentIdAndClassId(school, terminale.id()).size());
	}

	@Test
	void seedsBothSubsystemsWithoutMixingTheirSubjects() {
		Set<EstablishmentType> types = Set.of(EstablishmentType.COLLEGE, EstablishmentType.SECONDARY);
		UUID school = school(types);

		provisioning.provision(school, types);

		assertEquals(List.of("1ERE", "2NDE", "3EME", "4EME", "5EME", "6EME", "FORM1", "FORM2", "FORM3", "FORM4", "FORM5", "TLE"),
			codes(classes.findAllByEstablishmentId(school)));
		var subjectCodes = subjectCodes(school);
		assertTrue(subjectCodes.containsAll(List.of("FRANCAIS", "ENGLISH")));
		// Chaque classe ne reçoit que les matières de son propre sous-système.
		SchoolClass form1 = classes.findAllByEstablishmentId(school).stream()
			.filter(c -> c.code().equals("FORM1")).findFirst().orElseThrow();
		var form1Subjects = assignments.findAllByEstablishmentIdAndClassId(school, form1.id()).stream()
			.map(a -> subjects.findByIdAndEstablishmentId(a.subjectId(), school).orElseThrow().code()).toList();
		assertTrue(form1Subjects.contains("ENGLISH"));
		assertTrue(form1Subjects.stream().noneMatch(code -> code.equals("FRANCAIS")));
	}

	@Test
	void createsASharedSubjectOnlyOnceAcrossCycles() {
		Set<EstablishmentType> types = Set.of(EstablishmentType.PRIMAIRE, EstablishmentType.COLLEGE);
		UUID school = school(types);

		provisioning.provision(school, types);

		// FRANCAIS appartient aux deux cycles : son code est unique dans l'établissement.
		assertEquals(1, subjectCodes(school).stream().filter(code -> code.equals("FRANCAIS")).count());
		assertEquals(13, classes.findAllByEstablishmentId(school).size());
	}

	private UUID school(Set<EstablishmentType> types) {
		Establishment establishment = LicensedEstablishmentFixture.create(establishments, licenses,
			"PRV-" + UUID.randomUUID().toString().substring(0, 8), "Provisioning school", types);
		return establishment.id();
	}

	private List<String> codes(List<SchoolClass> schoolClasses) {
		return schoolClasses.stream().map(SchoolClass::code).sorted().toList();
	}

	private List<String> subjectCodes(UUID school) {
		return subjects.findAllByEstablishmentId(school).stream().map(Subject::code).toList();
	}
}
